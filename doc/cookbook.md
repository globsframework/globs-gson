# globs-gson cookbook

`org.globsframework:globs-gson` — Globs and GlobTypes as JSON. Read the core cookbook first (declaring a
type, set/unset). Every snippet is executed by
`src/test/java/org/globsframework/json/doc/CookbookTest.java`: keep the two in sync.

```java
import org.globsframework.json.GSonUtils;                          // encode / decode, Globs and GlobTypes
import org.globsframework.json.annotations.AllJsonAnnotations;     // RESOLVER for decodeGlobType
import org.globsframework.json.annotations.IsJsonContent;          // field annotations: json.annotations
import org.globsframework.json.annotations.JsonHideValue;
import org.globsframework.json.GlobJsonService;                    // the precompiled path (end of this page)
import org.globsframework.json.GlobJson;
import org.globsframework.json.ToStringFieldJsonSerializer;
import org.globsframework.json.field.JsonSerializerServiceImpl;
import org.globsframework.core.metamodel.GlobTypeResolver;         // core: type name -> GlobType
```

There is no Jackson and no plain `Gson` on a Glob: a `Glob` is not a bean, `new Gson().toJson(glob)`
fails. Go through `GSonUtils` (or `GlobJsonService`).

## Globs ⇄ JSON

```java
String json = GSonUtils.encode(order, false);           // false: no "_kind" property
Glob back = GSonUtils.decode(json, Order.TYPE);
Glob[] many = GSonUtils.decodeArray("[{…},{…}]", Order.TYPE);
String pretty = GSonUtils.niceEncode(order, false);     // indented
```

Several Globs as one JSON array (`decodeArray` reads it back, `[]` gives an empty array):

```java
String array = GSonUtils.encode(orders.toArray(Glob[]::new), false);   // [{…},{…}], no "_kind"
GSonUtils.encode(writer, orders, false, false);                          // a Collection<Glob> to a Writer
List<Glob> back = List.of(GSonUtils.decodeArray(array, Order.TYPE));
```

`decode` returns a `Glob`; call `duplicate()` on it for a `MutableGlob` to modify.

Mapping:

- Property names are the field names given to `declareXxxField`.
- Unset fields are not written. On reading, a missing property leaves the field **unset**, an explicit
  `null` sets it to null, a property the type does not have is **ignored**, and a value of the wrong JSON
  kind (`"abc"` for an integer) throws.
- Nested Globs are objects, Glob arrays are arrays of objects, primitive arrays are arrays.
- A union value is an object with one property named after the type of the value:
  `{"main":{"Circle":{"radius":1.0}}}` — the kind survives the round trip.
- `BigDecimal` is a JSON number; `LocalDate` / `ZonedDateTime` are ISO-8601 strings (unless the field
  has a `JsonDateFormat` / `JsonDateTimeFormat` annotation).

## Raw JSON in a string field

A string field annotated `IsJsonContent` holds a JSON value as text: decoding stores the object (or
array) found there as its JSON text, encoding writes the text back as JSON, not as a quoted string.

```java
EXTRA = builder.declareStringField("extra", IsJsonContent.UNIQUE_GLOB);
Glob glob = GSonUtils.decode("{\"extra\":{\"color\":\"red\",\"sizes\":[1,2]}}", Item.TYPE);
String text = glob.get(Item.EXTRA);                     // {"color":"red","sizes":[1,2]}
String json = GSonUtils.encode(glob, false);            // {"extra":{"color":"red","sizes":[1,2]}}
```

## Documents of several types: `_kind`

```java
String json = GSonUtils.encode(glob, true);              // adds "_kind":"Order"
Glob any = GSonUtils.decode(json, name -> name.equals("Order") ? Order.TYPE : null);   // a GlobTypeResolver
Glob some = GSonUtils.decode(json, GlobTypeResolver.from(Order.TYPE, Invoice.TYPE));  // a fixed set of types
```

The `_kind` value is the type name (the one given to `GlobTypeBuilderFactory.create`); dispatch on
`glob.getType()`. A `_kind` the resolver does not know (it returns null) throws core's `TypeNotFound`
(`org.globsframework.core.utils.exceptions`): catch it to report your own error.

## Hiding values in logs

```java
PASSWORD = builder.declareStringField("password", JsonHideValue.UNIQUE_GLOB);
GSonUtils.encodeHidSensitiveData(account);               // "password":"****", with "_kind"
```

## GlobType ⇄ JSON

A type can be sent as JSON and rebuilt where its Java class does not exist:

```java
String typeJson = GSonUtils.encodeGlobType(Order.TYPE);  // name, fields, kinds, annotations, nested types
GlobType type = GSonUtils.decodeGlobType(typeJson, AllJsonAnnotations.RESOLVER, false);
Glob data = GSonUtils.decode(dataJson, type);
String region = data.get(type.getField("region").asStringField());   // no static fields: look them up
```

- The annotations are Globs too (the key is a `KeyField` annotation), and their types are resolved by
  name. `AllJsonAnnotations.RESOLVER` knows core's and globs-gson's; chain your own annotation types
  with `GlobTypeResolver.chain(AllJsonAnnotations.RESOLVER, MyAnnotations.MODEL::findType)`.
- The last argument, `ignore`, says what to do with an unknown annotation type: `false` throws
  `TypeNotFound`, `true` drops the annotation **silently** — with a resolver that does not know `KeyField`,
  the rebuilt type then has no key. Prefer `false`.
- The rebuilt type is a new instance (`!= Order.TYPE`), with the same name, fields, order and key.

## GlobJsonService: the precompiled path, with more options

`GSonUtils` covers the common case. `GlobJsonService` (`org.globsframework.json.field.JsonSerializerServiceImpl`)
precompiles one serializer per type — faster for repeated encodes of the same type — and is the **only**
path supporting per-field custom serializers and `JsonFlatten`. Executed by
`src/test/java/org/globsframework/json/doc/GlobJsonServiceCookbookTest.java`.

```java
GlobJsonService service = new JsonSerializerServiceImpl();   // keep one: it caches per type
GlobJson json = service.get(Money.TYPE);
json.write(glob, writer);              // json.write(glob, writer, true) adds "_kind" (first level only)
json.write(globArray, writer);         // a JSON array
Glob back = json.read(reader);
Glob[] many = json.readArray(reader);
```

- **Custom text for one field** (`GlobJsonService` only; `GSonUtils` ignores it): register a
  `ToStringFieldJsonSerializer` on the field. `serialize` receives the whole Glob.

```java
AMOUNT = builder.buildField("amount")
        .register(ToStringFieldJsonSerializer.class, new ToStringFieldJsonSerializer() {
            public String serialize(Glob glob) { return glob.get(Money.AMOUNT) + " EUR"; }
            public void deserialize(String value, MutableGlob glob) { glob.set(Money.AMOUNT, value.replace(" EUR", "")); }
        })
        .asStringField();
```

- **Hide values** (`JsonHideValue` fields as `"****"`, no `_kind`):
  `new GlobJsonImpl(TYPE, service.getSerializerHide(TYPE), service.getDeSerializer(TYPE))`.
- **Objects with free keys** (`{"a":"1","b":"2"}`, `GlobJsonService` only): `JsonFlatten` on the type, the
  array that receives the unknown names marked `JsonFlattenTargetArray`, and in the element type the key
  field `JsonFlattenAttribute` and the value field `JsonFlattenTargetAttribute` (or a nested `JsonFlatten`
  type for nested objects). **Ordinary fields of a `JsonFlatten` type are read but not written back.**
  `GSonUtils` writes the array as a plain array.
- **Also in `GSonUtils`**: an array written as an object keyed by one field of its elements
  (`JsonAsObject` on the `GlobArrayField`, `JsonValueAsField` on the key field of the element type:
  `{"responses":{"200":{"description":"ok"}}}`); a string field holding raw JSON (`IsJsonContent`); a
  date pattern (`JsonDateFormat.TYPE.instantiate().set(JsonDateFormat.FORMAT, "dd/MM/yyyy")`, or
  `JsonDateTimeFormat.create(pattern, useLocalZone, nullValue)`).

## Pitfalls

- `encode(glob)` means `encode(glob, false)`; `encodeHidSensitiveData` always writes `_kind`.
