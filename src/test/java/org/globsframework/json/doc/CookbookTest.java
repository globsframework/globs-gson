package org.globsframework.json.doc;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.metamodel.GlobTypeResolver;
import org.globsframework.core.metamodel.annotations.KeyField;
import org.globsframework.core.metamodel.fields.*;
import org.globsframework.core.model.Glob;
import org.globsframework.core.utils.exceptions.TypeNotFound;
import org.globsframework.json.GSonUtils;
import com.google.gson.Gson;
import org.globsframework.core.model.MutableGlob;
import org.globsframework.json.annotations.AllJsonAnnotations;
import org.globsframework.json.annotations.IsJsonContent;
import org.globsframework.json.annotations.JsonHideValue;
import org.junit.Test;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.Assert.*;

/**
 * Executes the snippets and claims of {@code doc/cookbook.md}. When one of them changes, change the
 * other.
 */
public class CookbookTest {

    public static class Line {
        public static final GlobType TYPE;
        public static final StringField PRODUCT;
        public static final IntegerField QUANTITY;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Line");
            PRODUCT = builder.declareStringField("product");
            QUANTITY = builder.declareIntegerField("quantity");
            TYPE = builder.build();
        }
    }

    public static class Order {
        public static final GlobType TYPE;
        public static final StringField REGION;
        public static final LongField NUMBER;
        public static final StringField COMMENT;
        public static final BigDecimalField TOTAL;
        public static final DateField DAY;
        public static final IntegerArrayField SCORES;
        public static final GlobArrayField<?> LINES;
        public static final StringField PASSWORD;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Order");
            REGION = builder.declareStringField("region", KeyField.ZERO);
            NUMBER = builder.declareLongField("number", KeyField.ONE);
            COMMENT = builder.declareStringField("comment");
            TOTAL = builder.declareBigDecimalField("total");
            DAY = builder.declareDateField("day");
            SCORES = builder.declareIntegerArrayField("scores");
            LINES = builder.declareGlobArrayField("lines", () -> Line.TYPE);
            PASSWORD = builder.declareStringField("password", JsonHideValue.UNIQUE_GLOB);
            TYPE = builder.build();
        }
    }

    public static class Circle {
        public static final GlobType TYPE;
        public static final DoubleField RADIUS;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Circle");
            RADIUS = builder.declareDoubleField("radius");
            TYPE = builder.build();
        }
    }

    public static class Drawing {
        public static final GlobType TYPE;
        public static final GlobUnionField MAIN;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Drawing");
            @SuppressWarnings("unchecked")
            Supplier<GlobType>[] kinds = new Supplier[]{() -> Circle.TYPE};
            MAIN = builder.declareGlobUnionField("main", kinds);
            TYPE = builder.build();
        }
    }

    public static class Invoice {
        public static final GlobType TYPE;
        public static final StringField CODE;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Invoice");
            CODE = builder.declareStringField("code", KeyField.ZERO);
            TYPE = builder.build();
        }
    }

    public static class Item {
        public static final GlobType TYPE;
        public static final StringField EXTRA;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Item");
            EXTRA = builder.declareStringField("extra", IsJsonContent.UNIQUE_GLOB);
            TYPE = builder.build();
        }
    }

    static Glob order() {
        return Order.TYPE.instantiate()
                .set(Order.REGION, "eu").set(Order.NUMBER, 42L)
                .set(Order.TOTAL, new BigDecimal("1.5")).set(Order.DAY, LocalDate.of(2020, 1, 2))
                .set(Order.SCORES, new int[]{1, 2})
                .set(Order.LINES, new Glob[]{Line.TYPE.instantiate().set(Line.PRODUCT, "bolt").set(Line.QUANTITY, 3)});
    }

    @Test
    public void globsToJson() {
        String json = GSonUtils.encode(order(), false);
        assertFalse(json, json.contains("_kind"));
        assertFalse(json, json.contains("comment"));
        assertTrue(json, json.contains("\"total\":1.5"));
        assertTrue(json, json.contains("\"day\":\"2020-01-02\""));
        assertTrue(json, json.contains("\"scores\":[1,2]"));
        assertEquals(json, GSonUtils.encode(order()));

        Glob back = GSonUtils.decode(json, Order.TYPE);
        assertEquals("bolt", back.get(Order.LINES)[0].get(Line.PRODUCT));
        assertEquals(LocalDate.of(2020, 1, 2), back.get(Order.DAY));
        assertFalse(back.isSet(Order.COMMENT));

        assertEquals(2, GSonUtils.decodeArray("[{\"region\":\"a\"},{\"region\":\"b\"}]", Order.TYPE).length);
        assertTrue(GSonUtils.niceEncode(order(), false).contains("\n"));
    }

    @Test
    public void arrays() throws Exception {
        List<Glob> orders = List.of(order(), Order.TYPE.instantiate().set(Order.REGION, "us").set(Order.COMMENT, null));
        String array = GSonUtils.encode(orders.toArray(Glob[]::new), false);
        assertTrue(array, array.startsWith("[") && !array.contains("_kind"));
        StringWriter writer = new StringWriter();
        GSonUtils.encode(writer, orders, false, false);
        assertEquals(GSonUtils.normalize(array), GSonUtils.normalize(writer.toString()));
        List<Glob> back = List.of(GSonUtils.decodeArray(array, Order.TYPE));
        assertEquals(2, back.size());
        assertEquals("bolt", back.get(0).get(Order.LINES)[0].get(Line.PRODUCT));
        assertFalse(back.get(0).isSet(Order.COMMENT));                       // unset stays unset
        assertTrue(back.get(1).isSet(Order.COMMENT) && back.get(1).isNull(Order.COMMENT));   // null stays null
        assertEquals(0, GSonUtils.decodeArray("[]", Order.TYPE).length);

        MutableGlob copy = GSonUtils.decode(GSonUtils.encode(order(), false), Order.TYPE).duplicate();
        copy.set(Order.COMMENT, "changed");
        assertEquals("changed", copy.get(Order.COMMENT));
        try {
            new Gson().toJson(order());
            fail("plain Gson cannot write a Glob");
        } catch (RuntimeException | StackOverflowError expected) {
        }
    }

    @Test
    public void rawJsonContent() {
        Glob glob = GSonUtils.decode("{\"extra\":{\"color\":\"red\",\"sizes\":[1,2]}}", Item.TYPE);
        assertEquals("{\"color\":\"red\",\"sizes\":[1,2]}", glob.get(Item.EXTRA));
        assertEquals("{\"extra\":{\"color\":\"red\",\"sizes\":[1,2]}}", GSonUtils.encode(glob, false));
    }

    @Test
    public void readingRules() {
        Glob glob = GSonUtils.decode("{\"region\":\"eu\",\"comment\":null,\"unknown\":1}", Order.TYPE);
        assertTrue(glob.isSet(Order.COMMENT));
        assertTrue(glob.isNull(Order.COMMENT));
        assertFalse(glob.isSet(Order.NUMBER));
        try {
            GSonUtils.decode("{\"number\":\"abc\"}", Order.TYPE);
            fail("a value of the wrong kind must throw");
        } catch (RuntimeException expected) {
        }
    }

    @Test
    public void unions() {
        Glob drawing = Drawing.TYPE.instantiate().set(Drawing.MAIN, Circle.TYPE.instantiate().set(Circle.RADIUS, 1.0));
        String json = GSonUtils.encode(drawing, false);
        assertEquals("{\"main\":{\"Circle\":{\"radius\":1.0}}}", json);
        assertSame(Circle.TYPE, GSonUtils.decode(json, Drawing.TYPE).get(Drawing.MAIN).getType());
    }

    @Test
    public void kind() {
        String json = GSonUtils.encode(order(), true);
        assertTrue(json, json.contains("\"_kind\":\"Order\""));
        Glob any = GSonUtils.decode(json, name -> name.equals("Order") ? Order.TYPE : null);
        assertSame(Order.TYPE, any.getType());
        GlobTypeResolver both = GlobTypeResolver.from(Order.TYPE, Invoice.TYPE);
        assertSame(Order.TYPE, GSonUtils.decode(json, both).getType());
        assertSame(Invoice.TYPE, GSonUtils.decode(GSonUtils.encode(Invoice.TYPE.instantiate().set(Invoice.CODE, "I1"), true), both).getType());
        try {
            GSonUtils.decode(json.replace("\"Order\"", "\"Other\""), both);
            fail("an unknown _kind must throw");
        } catch (TypeNotFound expected) {
        }
    }

    @Test
    public void hideValues() {
        String json = GSonUtils.encodeHidSensitiveData(order().duplicate().set(Order.PASSWORD, "secret"));
        assertTrue(json, json.contains("\"password\":\"****\""));
        assertTrue(json, json.contains("_kind"));
    }

    @Test
    public void globTypeToJson() {
        String typeJson = GSonUtils.encodeGlobType(Order.TYPE);
        GlobType type = GSonUtils.decodeGlobType(typeJson, AllJsonAnnotations.RESOLVER, false);
        assertNotSame(Order.TYPE, type);
        assertEquals("Order", type.getName());
        assertEquals(names(Order.TYPE), names(type));
        assertEquals(List.of("region", "number"), Arrays.stream(type.getKeyFields()).map(Field::getName).toList());
        GlobType line = ((GlobArrayField<?>) type.getField("lines")).getTargetType();
        assertEquals("Line", line.getName());

        Glob data = GSonUtils.decode("{\"region\":\"eu\",\"number\":42}", type);
        assertEquals("eu", data.get(type.getField("region").asStringField()));

        GlobTypeResolver chained = GlobTypeResolver.chain(AllJsonAnnotations.RESOLVER, name -> null);
        assertEquals(2, GSonUtils.decodeGlobType(typeJson, chained, false).getKeyFields().length);

        try {
            GSonUtils.decodeGlobType(typeJson, name -> null, false);
            fail("an unknown annotation type must throw when ignore is false");
        } catch (TypeNotFound expected) {
        }
        assertEquals(0, GSonUtils.decodeGlobType(typeJson, name -> null, true).getKeyFields().length);
    }

    static List<String> names(GlobType type) {
        return Arrays.stream(type.getFields()).map(f -> f.getName() + ":" + f.getDataType()).toList();
    }
}
