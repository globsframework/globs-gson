package org.globsframework.json.doc;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.metamodel.fields.*;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.MutableGlob;
import org.globsframework.json.GSonUtils;
import org.globsframework.json.GlobJson;
import org.globsframework.json.GlobJsonService;
import org.globsframework.json.ToStringFieldJsonSerializer;
import org.globsframework.json.annotations.*;
import org.globsframework.json.field.GlobJsonImpl;
import org.globsframework.json.field.JsonSerializerServiceImpl;
import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.time.LocalDate;

import static org.junit.Assert.*;

/**
 * Executes the "GlobJsonService" section of {@code doc/cookbook.md}. When one of them changes, change the
 * other.
 */
public class GlobJsonServiceCookbookTest {

    public static class Money {
        public static final GlobType TYPE;
        public static final StringField AMOUNT;
        public static final StringField SECRET;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Money");
            AMOUNT = builder.buildField("amount")
                    .register(ToStringFieldJsonSerializer.class, new ToStringFieldJsonSerializer() {
                        public String serialize(Glob glob) {
                            return glob.get(Money.AMOUNT) + " EUR";
                        }

                        public void deserialize(String value, MutableGlob glob) {
                            glob.set(Money.AMOUNT, value.substring(0, value.length() - " EUR".length()));
                        }
                    })
                    .asStringField();
            SECRET = builder.declareStringField("secret", JsonHideValue.UNIQUE_GLOB);
            TYPE = builder.build();
        }
    }

    // {"name": "app", "a": "1", "b": "2"}: the names a and b are not fields, they are data
    public static class Settings {
        public static final GlobType TYPE;
        public static final StringField NAME;
        public static final GlobArrayField<?> ENTRIES;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Settings");
            builder.addAnnotation(JsonFlatten.UNIQUE_GLOB);
            NAME = builder.declareStringField("name");
            ENTRIES = builder.declareGlobArrayField("entries", () -> Entry.TYPE, JsonFlattenTargetArray.UNIQUE_GLOB);
            TYPE = builder.build();
        }
    }

    public static class Entry {
        public static final GlobType TYPE;
        public static final StringField KEY;
        public static final StringField VALUE;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Entry");
            KEY = builder.declareStringField("key", JsonFlattenAttribute.UNIQUE_GLOB);
            VALUE = builder.declareStringField("value", JsonFlattenTargetAttribute.UNIQUE_GLOB);
            TYPE = builder.build();
        }
    }

    // {"responses": {"200": {"description": "ok"}, "404": {...}}}: an array written as an object keyed by "code"
    public static class Operation {
        public static final GlobType TYPE;
        public static final GlobArrayField<?> RESPONSES;
        public static final StringField RAW;
        public static final DateField DAY;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Operation");
            RESPONSES = builder.declareGlobArrayField("responses", () -> Response.TYPE, JsonAsObject.UNIQUE_GLOB);
            RAW = builder.declareStringField("raw", IsJsonContent.UNIQUE_GLOB);
            DAY = builder.declareDateField("day", JsonDateFormat.TYPE.instantiate().set(JsonDateFormat.FORMAT, "dd/MM/yyyy"));
            TYPE = builder.build();
        }
    }

    public static class Response {
        public static final GlobType TYPE;
        public static final StringField CODE;
        public static final StringField DESCRIPTION;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Response");
            CODE = builder.declareStringField("code", JsonValueAsField.UNIQUE_GLOB);
            DESCRIPTION = builder.declareStringField("description");
            TYPE = builder.build();
        }
    }

    static String write(GlobJson json, Glob glob) throws IOException {
        StringWriter writer = new StringWriter();
        json.write(glob, writer);
        return writer.toString();
    }

    @Test
    public void service() throws IOException {
        GlobJsonService service = new JsonSerializerServiceImpl();      // keep one: it caches per type
        GlobJson json = service.get(Money.TYPE);

        Glob money = Money.TYPE.instantiate().set(Money.AMOUNT, "12").set(Money.SECRET, "s");
        String text = write(json, money);
        assertEquals("{\"amount\":\"12 EUR\",\"secret\":\"s\"}", text);

        StringWriter withKind = new StringWriter();
        json.write(money, withKind, true);
        assertEquals("{\"_kind\":\"Money\",\"amount\":\"12 EUR\",\"secret\":\"s\"}", withKind.toString());

        Glob back = json.read(new StringReader(text));
        assertEquals("12", back.get(Money.AMOUNT));

        StringWriter array = new StringWriter();
        json.write(new Glob[]{money, money}, array);
        assertEquals(2, json.readArray(new StringReader(array.toString())).length);

        // GSonUtils ignores the ToStringFieldJsonSerializer
        assertEquals("{\"amount\":\"12\",\"secret\":\"s\"}", GSonUtils.encode(money, false));
    }

    @Test
    public void hideSensitiveData() throws IOException {
        JsonSerializerServiceImpl service = new JsonSerializerServiceImpl();
        GlobJson hiding = new GlobJsonImpl(Money.TYPE, service.getSerializerHide(Money.TYPE), service.getDeSerializer(Money.TYPE));
        assertEquals("{\"amount\":\"12 EUR\",\"secret\":\"****\"}",
                write(hiding, Money.TYPE.instantiate().set(Money.AMOUNT, "12").set(Money.SECRET, "s")));
    }

    @Test
    public void flatten() throws IOException {
        GlobJson json = new JsonSerializerServiceImpl().get(Settings.TYPE);
        Glob settings = json.read(new StringReader("{\"name\":\"app\",\"a\":\"1\",\"b\":\"2\"}"));
        assertEquals("app", settings.get(Settings.NAME));
        Glob[] entries = settings.get(Settings.ENTRIES);
        assertEquals(2, entries.length);
        assertEquals("a", entries[0].get(Entry.KEY));
        assertEquals("1", entries[0].get(Entry.VALUE));
        // the ordinary field is read but NOT written back: only the flattened entries are
        assertEquals("{\"a\":\"1\",\"b\":\"2\"}", write(json, settings));

        // GSonUtils does not know JsonFlatten: the array is written as an array
        assertTrue(GSonUtils.encode(settings, false).contains("\"entries\":["));
    }

    @Test
    public void arrayAsObjectRawJsonAndDateFormat() throws IOException {
        Glob operation = Operation.TYPE.instantiate()
                .set(Operation.RESPONSES, new Glob[]{
                        Response.TYPE.instantiate().set(Response.CODE, "200").set(Response.DESCRIPTION, "ok"),
                        Response.TYPE.instantiate().set(Response.CODE, "404").set(Response.DESCRIPTION, "missing")})
                .set(Operation.RAW, "{\"x\":[1,2]}")
                .set(Operation.DAY, LocalDate.of(2024, 2, 29));
        String expected = "{\"responses\":{\"200\":{\"description\":\"ok\"},\"404\":{\"description\":\"missing\"}},"
                          + "\"raw\":{\"x\":[1,2]},\"day\":\"29/02/2024\"}";
        GlobJson json = new JsonSerializerServiceImpl().get(Operation.TYPE);
        assertEquals(expected, write(json, operation));
        assertEquals(expected, GSonUtils.encode(operation, false));         // these three work in GSonUtils too

        Glob back = json.read(new StringReader(expected));
        assertEquals("404", back.get(Operation.RESPONSES)[1].get(Response.CODE));
        assertEquals(LocalDate.of(2024, 2, 29), back.get(Operation.DAY));
        assertEquals("{\"x\":[1,2]}", back.get(Operation.RAW));
    }
}
