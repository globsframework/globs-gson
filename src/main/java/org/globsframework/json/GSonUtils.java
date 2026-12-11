package org.globsframework.json;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import org.globsframework.core.functional.FunctionalKey;
import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeResolver;
import org.globsframework.core.metamodel.fields.DateField;
import org.globsframework.core.metamodel.fields.DateTimeField;
import org.globsframework.core.metamodel.fields.Field;
import org.globsframework.core.model.FieldSetter;
import org.globsframework.core.model.FieldValues;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.Key;
import org.globsframework.core.utils.Strings;
import org.globsframework.json.annotations.JsonDateFormat;
import org.globsframework.json.annotations.JsonDateTimeFormat;
import org.globsframework.json.helper.ISO8601Utils;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Reads and writes Globs, and GlobTypes, as JSON.
 * <pre>{@code
 * String json = GSonUtils.encode(order, false);        // {"id":1,"lines":[{"product":"bolt"}]}
 * Glob back = GSonUtils.decode(json, Order.TYPE);
 * Glob[] many = GSonUtils.decodeArray(jsonArray, Order.TYPE);
 * }</pre>
 * <b>Mapping.</b>
 * <ul>
 * <li>A Glob is a JSON object whose property names are the field names
 *     ({@link org.globsframework.core.metamodel.fields.Field#getName()}).</li>
 * <li>Unset fields are not written. On reading, a missing property leaves the field unset, an explicit
 *     {@code null} sets it to null, and a property the type does not have is ignored. A value of the wrong
 *     JSON kind throws.</li>
 * <li>Nested Globs are objects, Glob arrays are arrays of objects, a union value is an object with one
 *     property named after the type of the value: {@code {"shape":{"Circle":{"radius":1.0}}}}.</li>
 * <li>{@code BigDecimal} is written as a JSON number, dates and date-times as ISO-8601 strings unless the
 *     field carries a {@code JsonDateFormat} / {@code JsonDateTimeFormat} annotation.</li>
 * <li>{@code withKind = true} adds a {@code "_kind"} property holding the type name, which lets
 *     {@link #decode(String, GlobTypeResolver)} find the type of a document it does not know in advance.</li>
 * </ul>
 * <b>Custom serializers are not applied.</b> {@code GSonUtils} does not use the custom field
 * serialization/deserialization declared with {@code ToStringFieldJsonSerializer}; use
 * {@link GlobJsonService} when a type relies on it.
 * <p>
 * <b>Overloads.</b> Most methods come in a {@code String} flavour and a {@link Reader} / {@link Writer} flavour
 * that streams without building the whole document in memory. The {@code String} flavours go through
 * {@link NoLockStringReader} and {@link StringWriterToBuilder}, which avoid the synchronization of
 * {@code StringReader} / {@code StringWriter}. Methods never close the given reader or writer.
 * <p>
 * <b>Errors.</b> I/O errors and malformed JSON are rethrown unchecked ({@code RuntimeException} or Gson's
 * {@code IllegalStateException}).
 * <p>
 * All methods are static and thread-safe; the date formatter caches are concurrent maps.
 */
public class GSonUtils {
    /**
     * Cache of the {@link DateTimeFormatter}s built from {@code JsonDateFormat} patterns, keyed by pattern.
     * Filled by {@link #getCachedDateFormatter(DateField)}; exposed for that purpose only.
     */
    public static Map<String, DateTimeFormatter> CACHE_DATE = new ConcurrentHashMap<>();
    /**
     * Cache of the date-time formatter chosen for each field, filled by
     * {@link #getCachedDateTimeFormatter(DateTimeField)}; exposed for that purpose only.
     */
    public static Map<Field, FormaterForDateTime> CACHE_DATE_TIME = new ConcurrentHashMap<>();

    /**
     * Reads a JSON object as a Glob of {@code globType}. See the class comment for the mapping.
     * The document must be an object: a top-level JSON {@code null} throws.
     *
     * @return a Glob whose fields are set for the properties present in the JSON
     */
    public static Glob decode(String json, GlobType globType) {
        return decode(new NoLockStringReader(json), globType);
    }

    /**
     * Same as {@link #decode(String, GlobType)}, reading from {@code reader}.
     */
    public static Glob decode(Reader reader, GlobType globType) {
        Glob glob = null;
        try {
            JsonReader in = new JsonReader(reader);
            in.beginObject();
            glob = GlobGSonDeserializer.readFields(in, globType);
            in.endObject();
        } catch (IOException e) {
            throw new RuntimeException("Fail to convert to Glob", e);
        }
        return glob;
    }

    /**
     * Reads a JSON object of {@code globType} into an existing setter (typically a {@code MutableGlob})
     * instead of creating a Glob. Only the properties present in the JSON are set; the other fields of
     * {@code fieldSetter} keep their values, so this merges a partial document into a Glob.
     */
    public static void decode(Reader reader, GlobType globType, FieldSetter<?> fieldSetter) {
        try {
            JsonReader in = new JsonReader(reader);
            in.beginObject();
            GlobGSonDeserializer.read(in, globType, fieldSetter);
            in.endObject();
        } catch (IOException e) {
            throw new RuntimeException("Fail to convert to Glob", e);
        }
    }

    /**
     * Reads a JSON object whose type is given by its {@code "_kind"} property, as written by
     * {@link #encode(Glob, boolean) encode(glob, true)}. {@code "_kind"} is fastest as the first property
     * (the fields are then read directly); elsewhere in the object it is still found, at the cost of buffering
     * the object. An object without {@code "_kind"} throws.
     *
     * @param resolver finds the type from the value of {@code "_kind"}
     * @return the Glob, or {@code null} for a JSON {@code null}
     */
    public static Glob decode(String json, GlobTypeResolver resolver) {
        try {
            return GlobGSonDeserializer.read(new JsonReader(new NoLockStringReader(json)), resolver);
        } catch (IOException e) {
            throw new RuntimeException("Fail to read", e);
        }
    }

    /**
     * Same as {@link #decode(String, GlobTypeResolver)}, reading from {@code reader}.
     */
    public static Glob decode(Reader reader, GlobTypeResolver resolver) {
        try {
            return GlobGSonDeserializer.read(new JsonReader(reader), resolver);
        } catch (IOException e) {
            throw new RuntimeException("Fail to read", e);
        }
    }

    /**
     * Reads a JSON array of objects, all of {@code globType}. A {@code null} element gives a {@code null}
     * entry in the result.
     */
    public static Glob[] decodeArray(String str, GlobType globType) {
        return decodeArray(new NoLockStringReader(str), globType);
    }

    /**
     * Same as {@link #decodeArray(String, GlobType)}, reading from {@code reader}.
     */
    public static Glob[] decodeArray(Reader reader, GlobType globType) {
        List<Glob> globs = new ArrayList<>();
        decodeArray(reader, globType, globs::add);
        return globs.toArray(new Glob[0]);
    }

    /**
     * Streaming form of {@link #decodeArray(String, GlobType)}: each element is handed to {@code consumer} as
     * soon as it is read, without collecting the array.
     */
    public static long decodeArray(String str, GlobType globType, Consumer<Glob> consumer) {
        return decodeArray(new NoLockStringReader(str), globType, consumer);
    }

    /**
     * Reads a JSON array of objects of {@code globType} from {@code reader}, handing each element to
     * {@code consumer} as soon as it is read: suited to large documents. A {@code null} element is passed as
     * {@code null}.
     *
     * @return the number of elements read, {@code null} ones included
     */
    public static long decodeArray(Reader reader, GlobType globType, Consumer<Glob> consumer) {
        long count = 0;
        try {
            JsonReader in = new JsonReader(reader);
            in.beginArray();
            JsonToken peek = in.peek();
            while (peek != JsonToken.END_ARRAY) {
                if (peek == JsonToken.NULL) {
                    in.nextNull();
                    consumer.accept(null);
                } else {
                    in.beginObject();
                    Glob e = GlobGSonDeserializer.readFields(in, globType);
                    in.endObject();
                    consumer.accept(e);
                }
                count++;
                peek = in.peek();
            }
            in.endArray();
        } catch (IOException e) {
            throw new RuntimeException("Fail to convert to Glob", e);
        }
        return count;
    }

    /**
     * Reads a JSON array of objects that may be of different types, each carrying its type in a
     * {@code "_kind"} property, as written by {@link #encodeWithKind(Glob[])}. See
     * {@link #decode(String, GlobTypeResolver)}. A {@code null} element gives a {@code null} entry.
     */
    public static Glob[] decodeArray(Reader reader, GlobTypeResolver resolver) {
        List<Glob> globs = new ArrayList<>();
        decodeArray(reader, resolver, globs::add);
        return globs.toArray(new Glob[0]);
    }

    /**
     * Streaming form of {@link #decodeArray(Reader, GlobTypeResolver)}: each element, possibly {@code null},
     * is handed to {@code consumer} as soon as it is read.
     *
     * @return the number of elements read, {@code null} ones included
     */
    public static long decodeArray(Reader reader, GlobTypeResolver resolver, Consumer<Glob> consumer) {
        long count = 0;
        try {
            JsonReader in = new JsonReader(reader);
            in.beginArray();
            while (in.peek() != JsonToken.END_ARRAY) {
                Glob e = GlobGSonDeserializer.read(in, resolver);
                consumer.accept(e);
                count++;
            }
            in.endArray();
        } catch (IOException e) {
            throw new RuntimeException("Fail to convert to Glob", e);
        }
        return count;
    }

    /**
     * Like {@link #encode(Glob, boolean) encode(glob, true)}, but the string fields annotated
     * {@code JsonHideValue} are written as {@code "****"}: for logs.
     */
    public static String encodeHidSensitiveData(Glob glob) {
        StringBuilder stringBuilder = new StringBuilder();
        Writer out = new StringWriterToBuilder(stringBuilder);
        encode(out, glob, true, false, true);
        return stringBuilder.toString();
    }

    /**
     * Same as {@link #encode(Glob, boolean) encode(glob, false)}.
     */
    public static String encode(Glob glob) {
        return encode(glob, false);
    }

    /**
     * Writes a Glob as a compact JSON object. See the class comment for the mapping.
     *
     * @param withKind whether to add a {@code "_kind"} property with the type name
     */
    public static String encode(Glob glob, boolean withKind) {
        StringBuilder stringBuilder = new StringBuilder();
        Writer out = new StringWriterToBuilder(stringBuilder);
        encode(out, glob, withKind);
        return stringBuilder.toString();
    }

    /**
     * Writes the values of a functional key as a JSON object, one property per field of the key; no
     * {@code "_kind"}.
     */
    public static String encode(FunctionalKey functionalKey) {
        StringBuilder stringBuilder = new StringBuilder();
        Writer out = new StringWriterToBuilder(stringBuilder);
        encodeFieldValues(out, functionalKey);
        return stringBuilder.toString();
    }

    /**
     * Same as {@link #encode(Key, boolean) encode(key, false)}.
     */
    public static String encode(Key key) {
        return encode(key, false);
    }

    /**
     * Writes a key as a JSON object holding only its key fields: {@code {"id":3}}.
     *
     * @param withKind whether to add a {@code "_kind"} property with the type name, first in the object
     */
    public static String encode(Key key, boolean withKind) {
        StringBuilder stringBuilder = new StringBuilder();
        Writer out = new StringWriterToBuilder(stringBuilder);
        encode(out, key, withKind, false);
        return stringBuilder.toString();
    }

    /**
     * Same as {@link #niceEncode(Glob, boolean) niceEncode(glob, false)}.
     */
    public static String niceEncode(Glob glob) {
        return niceEncode(glob, false);
    }

    /**
     * Like {@link #encode(Glob, boolean)}, on several lines and indented by one space, for a human reader.
     */
    public static String niceEncode(Glob glob, boolean withKind) {
        StringBuilder stringBuilder = new StringBuilder();
        Writer out = new StringWriterToBuilder(stringBuilder);
        encode(out, glob, withKind, true, false);
        return stringBuilder.toString();
    }

    /**
     * Writes the description of a type as JSON: its name, its fields with their kinds and annotations, and the
     * types it depends on (nested Glob types, annotation types). Read it back with
     * {@link #decodeGlobType(String, GlobTypeResolver, boolean)}.
     *
     * @return a JSON array whose first element describes {@code globType}, or {@code null} if
     * {@code globType} is {@code null}
     */
    public static String encodeGlobType(GlobType globType) {
        if (globType == null) {
            return null;
        }
        GlobTypeSet globTypeSet = GlobTypeSet.export(globType);
        Gson gson = GlobsGson.create(name -> null);
        return gson.toJson(globTypeSet);
    }

    /**
     * Rebuilds a type from the JSON written by {@link #encodeGlobType(GlobType)}. The result is a new
     * {@code GlobType}, distinct from the one that was encoded; nested types are rebuilt too.
     * <p>
     * Annotations are Globs whose types must be resolved by name, including {@code KeyField}: pass a resolver
     * that knows them: {@code AllJsonAnnotations.RESOLVER} (core and JSON annotations), chained with the
     * annotation models of other modules if needed ({@code GlobTypeResolver.chain(...)}).
     * <pre>{@code
     * GlobType type = GSonUtils.decodeGlobType(json, AllJsonAnnotations.RESOLVER, false);
     * Glob data = GSonUtils.decode(dataJson, type);
     * }</pre>
     *
     * @param resolver finds the annotation types (and other referenced types) by name
     * @param ignore   what to do with an annotation whose type the resolver does not know: {@code false}
     *                 throws {@code TypeNotFound}, {@code true} drops the annotation silently. Beware that
     *                 with {@code true} and a resolver that does not know {@code KeyField}, the rebuilt type
     *                 has no key.
     * @throws ArrayIndexOutOfBoundsException if the document holds no type (JSON {@code null} or
     *                                        {@code []}); use {@link #decodeOptGlobType} to accept that case
     */
    public static GlobType decodeGlobType(String json, GlobTypeResolver resolver, boolean ignore) {
        Gson gson = GlobsGson.createBuilder(resolver, ignore).create();
        GlobTypeSet globTypeSet = gson.fromJson(json, GlobTypeSet.class);
        return globTypeSet.globType[0];
    }

    /**
     * Like {@link #decodeGlobType(String, GlobTypeResolver, boolean)}, but an empty result is
     * {@link Optional#empty()}: a JSON {@code null} or an empty array.
     */
    public static Optional<GlobType> decodeOptGlobType(String json, GlobTypeResolver resolver, boolean ignore) {
        Gson gson = GlobsGson.createBuilder(resolver, ignore).create();
        GlobTypeSet globTypeSet = gson.fromJson(json, GlobTypeSet.class);
        return globTypeSet.globType.length == 0 ? Optional.empty() : Optional.of(globTypeSet.globType[0]);
    }

    /**
     * Same as {@link #encode(Glob)}, writing to {@code out}.
     */
    public static void encode(Writer out, Glob glob) {
        encode(out, glob, false, false, false);
    }

    /**
     * Same as {@link #encode(Glob, boolean)}, writing to {@code out}.
     */
    public static void encode(Writer out, Glob glob, boolean withKind) {
        encode(out, glob, withKind, false, false);
    }

    /**
     * Same as {@link #encode(Glob)}, appending to {@code out}.
     */
    public static void encode(StringBuilder out, Glob glob) {
        encode(out, glob, false);
    }

    /**
     * Same as {@link #encode(Glob, boolean)}, appending to {@code out}.
     */
    public static void encode(StringBuilder out, Glob glob, boolean withKind) {
        encode(out, glob, withKind, false);
    }

    /**
     * Appends a Glob to {@code stringBuilder}, through {@link StringWriterToBuilder} to avoid the
     * synchronization of a {@code StringWriter} (which writes to a {@code StringBuffer}).
     *
     * @param withKind whether to add a {@code "_kind"} property with the type name
     * @param nice     whether to indent the output, as {@link #niceEncode(Glob, boolean)} does
     */
    public static void encode(StringBuilder stringBuilder, Glob glob, boolean withKind, boolean nice) {
        encode(new StringWriterToBuilder(stringBuilder), glob, withKind, nice, false);
    }

    /**
     * Writes a Glob as a JSON object to {@code out}; every other {@code encode(Glob…)} variant ends here.
     * The writer is neither flushed nor closed.
     *
     * @param withKind          whether to add a {@code "_kind"} property with the type name, first in the object
     * @param nice              whether to indent the output
     * @param hideSensitiveData whether to write the string fields annotated {@code JsonHideValue} as
     *                          {@code "****"}, as {@link #encodeHidSensitiveData(Glob)} does
     */
    public static void encode(Writer out, Glob glob, boolean withKind, boolean nice, boolean hideSensitiveData) {
        try {
            JsonWriter jsonWriter = new JsonWriter(out);
            if (nice) {
                jsonWriter.setIndent(" ");
            }
            jsonWriter.beginObject();
            if (withKind) {
                jsonWriter.name(GlobsGson.KIND_NAME).value(glob.getType().getName());
            }
            JsonFieldValueWithWriterVisitor jsonFieldValueVisitor;
            if (hideSensitiveData) {
                jsonFieldValueVisitor = JsonFieldValueVisitorHideWithWriterSensitiveData.INSTANCE;
            } else {
                jsonFieldValueVisitor = JsonFieldValueWithWriterVisitor.INSTANCE;
            }
            glob.safeAccept(jsonFieldValueVisitor, jsonWriter);
            jsonWriter.endObject();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Writes any set of field values (a Glob, a key, a functional key…) as a JSON object, one property per
     * set field; no {@code "_kind"}, since a {@code FieldValues} has no type of its own.
     */
    public static void encodeFieldValues(Writer out, FieldValues fieldValues) {
        try {
            JsonWriter jsonWriter = new JsonWriter(out);
            jsonWriter.beginObject();
            fieldValues.safeAccept(JsonFieldValueWithWriterVisitor.INSTANCE, jsonWriter);
            jsonWriter.endObject();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Writes a key as a JSON object holding only its key fields, to {@code out}.
     *
     * @param withKind whether to add a {@code "_kind"} property with the type name, first in the object
     * @param nice     whether to indent the output
     */
    public static void encode(Writer out, Key key, boolean withKind, boolean nice) {
        try {
            JsonWriter jsonWriter = new JsonWriter(out);
            if (nice) {
                jsonWriter.setIndent(" ");
            }
            jsonWriter.beginObject();
            if (withKind) {
                jsonWriter.name(GlobsGson.KIND_NAME).value(key.getGlobType().getName());
            }
            key.safeAcceptOnKeyField(JsonFieldValueWithWriterVisitor.INSTANCE, jsonWriter);
            jsonWriter.endObject();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * The formatter used to read and write a date field: the pattern of its {@code JsonDateFormat}
     * annotation, cached by pattern in {@link #CACHE_DATE}, or {@link DateTimeFormatter#ISO_DATE} without
     * annotation. Used by the readers and writers of this module; useful to format a date the same way.
     */
    public static DateTimeFormatter getCachedDateFormatter(DateField field) {
        DateTimeFormatter dateConverter;
        if (field.hasAnnotation(JsonDateFormat.UNIQUE_KEY)) {
            Glob annotation = field.getAnnotation(JsonDateFormat.UNIQUE_KEY);
            String pattern = annotation.get(JsonDateFormat.FORMAT);
            DateTimeFormatter dateTimeFormatter = CACHE_DATE.get(pattern);
            if (dateTimeFormatter == null) {
                dateTimeFormatter = DateTimeFormatter.ofPattern(pattern);
                CACHE_DATE.put(pattern, dateTimeFormatter);
            }
            dateConverter = dateTimeFormatter;
        } else {
            dateConverter = DateTimeFormatter.ISO_DATE;
        }
        return dateConverter;
    }

    /**
     * Reads and writes the JSON string of a date-time field; see
     * {@link #getCachedDateTimeFormatter(DateTimeField)}.
     */
    public interface FormaterForDateTime {
        /**
         * @return the date-time, or {@code null} for the {@code nullValue} of the field's
         * {@code JsonDateTimeFormat} annotation
         */
        ZonedDateTime parse(String date);

        String format(ZonedDateTime date);
    }

    static class DefaultFormater implements FormaterForDateTime {
        private final DateTimeFormatter dateTimeFormatter;

        public DefaultFormater(DateTimeFormatter dateTimeFormatter) {
            this.dateTimeFormatter = dateTimeFormatter;
        }

        @Override
        public ZonedDateTime parse(String date) {
            return ZonedDateTime.from(dateTimeFormatter.parse(date));
        }

        @Override
        public String format(ZonedDateTime date) {
            return dateTimeFormatter.format(date);
        }
    }

    static class DefaultLocalFormater implements FormaterForDateTime {
        private final DateTimeFormatter dateTimeFormatter;
        private final ZoneId zone;

        public DefaultLocalFormater(DateTimeFormatter dateTimeFormatter, ZoneId zone) {
            this.dateTimeFormatter = dateTimeFormatter;
            this.zone = zone;
        }

        @Override
        public ZonedDateTime parse(String date) {
            return ZonedDateTime.of(LocalDateTime.from(dateTimeFormatter.parse(date)), zone);
        }

        @Override
        public String format(ZonedDateTime date) {
            return dateTimeFormatter.format(date);
        }
    }

    static class IsoWithZoneFormater implements FormaterForDateTime {
        private final static FormaterForDateTime formaterForDateTime = new IsoWithZoneFormater();

        public ZonedDateTime parse(String date) {
            return ZonedDateTime.from(DateTimeFormatter.ISO_DATE_TIME.parse(date));
        }

        public String format(ZonedDateTime date) {
            return DateTimeFormatter.ISO_DATE_TIME.format(date);
        }
    }

    static class IsoFastOffsetFormater implements FormaterForDateTime {
        private static IsoFastOffsetFormater formater = new IsoFastOffsetFormater();

        public ZonedDateTime parse(String date) {
            return ISO8601Utils.parse(date);
        }

        public String format(ZonedDateTime date) {
            return ISO8601Utils.format(date, false, true, true);
        }
    }

    static class IsoFastStrictOffsetFormater implements FormaterForDateTime {
        private static IsoFastStrictOffsetFormater formater = new IsoFastStrictOffsetFormater();

        public ZonedDateTime parse(String date) {
            return ISO8601Utils.parse(date);
        }

        public String format(ZonedDateTime date) {
            return ISO8601Utils.format(date, false, false, false);
        }
    }

    /**
     * The formatter used to read and write a date-time field, cached per field in {@link #CACHE_DATE_TIME}.
     * Chosen from the field's {@code JsonDateTimeFormat} annotation, first match wins:
     * <ol>
     * <li>{@code useFastIso8601}: hand-written ISO-8601, nanoseconds and offset, followed by {@code [zone]}
     *     when the zone is a region ({@code 2024-01-15T10:00:00.000000000+01:00[Europe/Paris]});</li>
     * <li>{@code strictIso8601}: the same, without fraction of second nor {@code [zone]}
     *     ({@code 2024-01-15T10:00:00+01:00});</li>
     * <li>{@code format}: that {@link DateTimeFormatter} pattern; with {@code useLocalZone} the text carries no
     *     zone and is read in the system default zone;</li>
     * <li>otherwise, as without annotation, {@link DateTimeFormatter#ISO_DATE_TIME}.</li>
     * </ol>
     * When the annotation sets {@code nullValue}, reading that string (case-insensitive) gives {@code null}.
     */
    public static FormaterForDateTime getCachedDateTimeFormatter(DateTimeField field) {
        final FormaterForDateTime formaterForDateTime = CACHE_DATE_TIME.get(field);
        if (formaterForDateTime != null) {
            return formaterForDateTime;
        }
        FormaterForDateTime dateConverter;
        Glob annotation = field.findAnnotation(JsonDateTimeFormat.UNIQUE_KEY);
        if (annotation != null) {
            if (annotation.isTrue(JsonDateTimeFormat.useFastIso8601)) {
                dateConverter = IsoFastOffsetFormater.formater;
            } else if (annotation.isTrue(JsonDateTimeFormat.strictIso8601)) {
                dateConverter = IsoFastStrictOffsetFormater.formater;
            } else {
                String pattern = annotation.get(JsonDateTimeFormat.format);
                if (Strings.isNotEmpty(pattern)) {
                    final boolean forceLocal = annotation.isTrue(JsonDateTimeFormat.useLocalZone);
                    if (forceLocal) {
                        dateConverter = new DefaultLocalFormater(DateTimeFormatter.ofPattern(pattern), ZoneId.systemDefault());
                    } else {
                        dateConverter = new DefaultFormater(DateTimeFormatter.ofPattern(pattern));
                    }
                } else {
                    dateConverter = IsoWithZoneFormater.formaterForDateTime;
                }
            }
            final String s = annotation.get(JsonDateTimeFormat.nullValue);
            if (Strings.isNotEmpty(s)) {
                dateConverter = new FilterNullFormater(s, dateConverter);
            }
        } else {
            dateConverter = IsoWithZoneFormater.formaterForDateTime;
        }
        CACHE_DATE_TIME.put(field, dateConverter);
        return dateConverter;
    }

    /**
     * Writes an array of Globs as a JSON array, with {@code "_kind"} and with the string fields annotated
     * {@code JsonHideValue} written as {@code "****"}: for logs. See {@link #encodeHidSensitiveData(Glob)}.
     */
    public static String encodeHidSensitiveData(Glob[] glob) {
        return encode(glob, true, true);
    }

    /**
     * Same as {@link #encode(Glob[], boolean) encode(globs, true)}; read it back with
     * {@link #decodeArray(Reader, GlobTypeResolver)}.
     */
    public static String encodeWithKind(Glob[] glob) {
        return encode(glob, true, false);
    }

    /**
     * Same as {@link #encode(Glob[], boolean) encode(globs, false)}.
     */
    public static String encodeWithoutKind(Glob[] glob) {
        return encode(glob, false, false);
    }

    /**
     * Writes an array of Globs, possibly of different types, as a compact JSON array of objects; a
     * {@code null} element is written as {@code null}.
     *
     * @param withKind whether to add a {@code "_kind"} property with the type name to each object
     */
    public static String encode(Glob[] glob, boolean withKind) {
        return encode(glob, withKind, false);
    }

    private static String encode(Glob[] glob, boolean withKind, boolean hideSensitiveData) {
        StringBuilder stringBuilder = new StringBuilder();
        StringWriterToBuilder out = new StringWriterToBuilder(stringBuilder);
        encode(out, glob, withKind, hideSensitiveData);
        return stringBuilder.toString();
    }

    /**
     * Same as {@link #encode(Glob[], boolean) encode(globs, false)}, writing to {@code writer}.
     */
    public static void encode(Writer writer, Glob[] glob) {
        encode(writer, glob, false, false);
    }

    /**
     * Same as {@link #encode(Glob[], boolean)}, writing to {@code writer}.
     */
    public static void encode(Writer writer, Glob[] glob, boolean withKind) {
        encode(writer, glob, withKind, false);
    }

    /**
     * See {@link #encode(Writer, Collection, boolean, boolean)}.
     */
    public static void encode(Writer writer, Glob[] glob, boolean withKind, boolean hideSensitiveData) {
        encode(writer, Arrays.asList(glob), withKind, hideSensitiveData);
    }

    /**
     * Writes Globs, possibly of different types, as a compact JSON array of objects to {@code writer}; a
     * {@code null} element is written as {@code null}. The writer is neither flushed nor closed. To write
     * Globs one at a time without collecting them first, use {@link WriteGlob}.
     *
     * @param withKind          whether to add a {@code "_kind"} property with the type name to each object
     * @param hideSensitiveData whether to write the string fields annotated {@code JsonHideValue} as
     *                          {@code "****"}
     */
    public static void encode(Writer writer, Collection<Glob> glob, boolean withKind, boolean hideSensitiveData) {
        try {
            JsonWriter jsonWriter = new JsonWriter(writer);

            JsonFieldValueWithWriterVisitor jsonFieldValueVisitor;
            if (hideSensitiveData) {
                jsonFieldValueVisitor = JsonFieldValueVisitorHideWithWriterSensitiveData.INSTANCE;
            } else {
                jsonFieldValueVisitor = JsonFieldValueWithWriterVisitor.INSTANCE;
            }

            jsonWriter.beginArray();
            for (Glob v : glob) {
                if (v == null) {
                    jsonWriter.nullValue();
                } else {
                    jsonWriter.beginObject();
                    if (withKind) {
                        jsonWriter.name(GlobsGson.KIND_NAME).value(v.getType().getName());
                    }
                    v.safeAccept(jsonFieldValueVisitor, jsonWriter);
                    jsonWriter.endObject();
                }
            }
            jsonWriter.endArray();
        } catch (IOException e) {
            throw new RuntimeException("In encode", e);
        }
    }

    /**
     * Rewrites any JSON document in compact form: whitespace removed, property order kept (not sorted).
     * Handy in tests to compare an expected JSON written by hand with an actual one.
     */
    public static String normalize(String json) {
        Gson gson = new Gson();
        return gson.toJson(JsonParser.parseReader(new NoLockStringReader(json)));
    }

    /**
     * Writes a JSON array of Globs one element at a time, for results too large to collect first:
     * <pre>{@code
     * GSonUtils.WriteGlob out = new GSonUtils.WriteGlob(writer, false);   // writes "["
     * for (Glob glob : source) {
     *     out.push(glob);
     * }
     * out.end();                                                          // writes "]"
     * }</pre>
     * Not thread-safe. {@code end()} neither flushes nor closes the writer. Unlike
     * {@link #encode(Writer, Collection, boolean, boolean)}, {@code push} does not accept {@code null}.
     */
    public static class WriteGlob {
        private final Writer writer;
        private final JsonWriter jsonWriter;
        private boolean withKind;

        /**
         * Opens the array, writing {@code "["} to {@code writer}.
         *
         * @param withKind whether to add a {@code "_kind"} property with the type name to each object
         */
        public WriteGlob(Writer writer, boolean withKind) {
            this.writer = writer;
            jsonWriter = new JsonWriter(writer);
            this.withKind = withKind;
            try {
                jsonWriter.beginArray();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        /**
         * Writes one Glob as the next element of the array.
         */
        public void push(Glob glob) {
            try {
                jsonWriter.beginObject();
                if (withKind) {
                    jsonWriter.name(GlobsGson.KIND_NAME).value(glob.getType().getName());
                }
                glob.safeAccept(JsonFieldValueWithWriterVisitor.INSTANCE, jsonWriter);
                jsonWriter.endObject();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        /**
         * Closes the array, writing {@code "]"}.
         */
        public void end() {
            try {
                jsonWriter.endArray();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /**
     * A {@link Writer} appending to a {@link StringBuilder}: a {@code StringWriter} without the
     * synchronization of its underlying {@code StringBuffer}. Not thread-safe; {@code flush} and
     * {@code close} do nothing.
     */
    public static class StringWriterToBuilder extends Writer {
        private final StringBuilder stringBuilder;

        public StringWriterToBuilder(StringBuilder stringBuilder) {
            this.stringBuilder = stringBuilder;
        }

        public void write(int c) throws IOException {
            stringBuilder.append(((char) c));
        }

        public void write(char[] cbuf, int off, int len) throws IOException {
            stringBuilder.append(cbuf, off, len);
        }

        public void write(char[] cbuf) throws IOException {
            stringBuilder.append(cbuf);
        }

        public void write(String str) throws IOException {
            stringBuilder.append(str);
        }

        public void write(String str, int off, int len) throws IOException {
            stringBuilder.append(str, off, off + len);
        }

        public void flush() throws IOException {

        }

        public void close() throws IOException {

        }

    }

    /**
     * A {@link Reader} over a {@link String}: a {@code StringReader} without its lock. Supports
     * {@code mark}/{@code reset}. Not thread-safe; {@code close} does nothing.
     */
    public static class NoLockStringReader extends Reader {
        private final String str;
        private final int length;
        private int next = 0;
        private int mark = 0;

        public NoLockStringReader(String s) {
            if (s == null) {
                throw new NullPointerException();
            }
            this.str = s;
            this.length = s.length();
        }


        public int read() throws IOException {
            if (next >= length)
                return -1;
            return str.charAt(next++);
        }

        public int read(char cbuf[], int off, int len) throws IOException {
            if ((off < 0) || (off > cbuf.length) || (len < 0) ||
                ((off + len) > cbuf.length) || ((off + len) < 0)) {
                throw new IndexOutOfBoundsException();
            } else if (len == 0) {
                return 0;
            }
            if (next >= length)
                return -1;
            int n = Math.min(length - next, len);
            str.getChars(next, next + n, cbuf, off);
            next += n;
            return n;
        }

        public long skip(long ns) throws IOException {
            if (next >= length)
                return 0;
            // Bound skip by beginning and end of the source
            long n = Math.min(length - next, ns);
            n = Math.max(-next, n);
            next += n;
            return n;
        }

        public boolean ready() throws IOException {
            return true;
        }

        public boolean markSupported() {
            return true;
        }

        public void mark(int readAheadLimit) throws IOException {
            if (readAheadLimit < 0) {
                throw new IllegalArgumentException("Read-ahead limit < 0");
            }
            mark = next;
        }

        public void reset() throws IOException {
            next = mark;
        }

        public void close() {
        }
    }

    private static class FilterNullFormater implements FormaterForDateTime {
        private final String dateToIgnore;
        private final FormaterForDateTime dateConverter;

        public FilterNullFormater(String DateToIgnore, FormaterForDateTime dateConverter) {
            dateToIgnore = DateToIgnore;
            this.dateConverter = dateConverter;
        }

        @Override
        public ZonedDateTime parse(String date) {
            return dateToIgnore.equalsIgnoreCase(date) ? null : dateConverter.parse(date);
        }

        @Override
        public String format(ZonedDateTime date) {
            return dateConverter.format(date);
        }
    }
}
