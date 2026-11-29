# globs-gson cookbook

`org.globsframework:globs-gson` — Globs and GlobTypes as JSON. Read the core cookbook first (declaring a
type, set/unset). Every snippet is executed by
`src/test/java/org/globsframework/json/doc/CookbookTest.java`: keep the two in sync.

```java


```

## Globs ⇄ JSON

```java
String json = GSonUtils.encode(order, false);           // false: no "_kind" property
Glob back = GSonUtils.decode(json, Order.TYPE);
Glob[] many = GSonUtils.decodeArray("[{…},{…}]", Order.TYPE);
String pretty = GSonUtils.niceEncode(order, false);     // indented
```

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

## Documents of several types: `_kind`

```java
String json = GSonUtils.encode(glob, true);              // adds "_kind":"Order"
Glob any = GSonUtils.decode(json, name -> name.equals("Order") ? Order.TYPE : null);   // a GlobTypeResolver
```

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
