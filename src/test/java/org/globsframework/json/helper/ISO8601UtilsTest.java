package org.globsframework.json.helper;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.metamodel.fields.DateTimeField;
import org.globsframework.core.model.Glob;
import org.globsframework.json.GSonUtils;
import org.globsframework.json.annotations.JsonDateTimeFormat;
import org.junit.Assert;
import org.junit.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

public class ISO8601UtilsTest {

    @Test
    public void testManyType() {
        Assert.assertEquals("2023-11-12T10:23:20Z", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20Z"), false, false, true));
        Assert.assertEquals("2023-11-12T10:23:20.111Z", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20.111Z"), true, false, true));
        Assert.assertEquals("2023-11-12T10:23:20.111222333Z", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20.111222333Z"), false, true, true));
        Assert.assertEquals("2023-11-12T10:23:20+01:00", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20+01:00"), false, false, true));
        Assert.assertEquals("2023-11-12T10:23:20.111+01:00", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20.111+01:00"), true, false, true));
        Assert.assertEquals("2023-11-12T10:23:20.111222333+01:00", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20.111222333+01:00"), false, true, true));
        Assert.assertEquals("2023-11-12T09:23:20+01:00", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20+02:00[Europe/Paris]"), false, false, false));
        Assert.assertEquals("2023-11-12T09:23:20+01:00[Europe/Paris]", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20+02:00[Europe/Paris]"), false, false, true));
        Assert.assertEquals("2023-11-12T09:23:20.111+01:00[Europe/Paris]", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20.111+02:00[Europe/Paris]"), true, false, true));
        Assert.assertEquals("2023-11-12T09:23:20.111222333+01:00[Europe/Paris]", ISO8601Utils.format(ISO8601Utils.parse("2023-11-12T10:23:20.111222333+02:00[Europe/Paris]"), false, true, true));
    }

    @Test
    public void formatWritesTheMonthAsIs() {
        Assert.assertEquals("2024-01-15T10:00:00Z",
                ISO8601Utils.format(ZonedDateTime.of(2024, 1, 15, 10, 0, 0, 0, ZoneOffset.UTC), false, false, false));
        Assert.assertEquals("2024-12-15T10:00:00Z",
                ISO8601Utils.format(ZonedDateTime.of(2024, 12, 15, 10, 0, 0, 0, ZoneOffset.UTC), false, false, false));
    }

    @Test
    public void formatThenParseRoundTripsEveryMonth() {
        for (int month = 1; month <= 12; month++) {
            ZonedDateTime date = ZonedDateTime.of(2024, month, 28, 10, 23, 20, 111_222_333, ZoneId.of("Europe/Paris"));
            // without fraction nor [zone]: same instant, to the second
            Assert.assertEquals(date.withNano(0).toInstant(), ISO8601Utils.parse(ISO8601Utils.format(date, false, false, false)).toInstant());
            // with nanoseconds and [zone]: identical
            Assert.assertEquals(date, ISO8601Utils.parse(ISO8601Utils.format(date, false, true, true)));
        }
    }

    @Test
    public void jsonRoundTripWithFastIso8601() {
        GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Event");
        DateTimeField at = builder.declareDateTimeField("at", JsonDateTimeFormat.TYPE.instantiate()
                .set(JsonDateTimeFormat.useFastIso8601, true));
        DateTimeField strictAt = builder.declareDateTimeField("strictAt", JsonDateTimeFormat.TYPE.instantiate()
                .set(JsonDateTimeFormat.strictIso8601, true));
        GlobType type = builder.build();

        ZonedDateTime december = ZonedDateTime.of(2024, 12, 31, 23, 59, 0, 0, ZoneOffset.UTC);
        Glob event = type.instantiate().set(at, december).set(strictAt, december);

        String json = GSonUtils.encode(event);
        Assert.assertEquals("{\"at\":\"2024-12-31T23:59:00.000000000Z\",\"strictAt\":\"2024-12-31T23:59:00Z\"}", json);
        Glob back = GSonUtils.decode(json, type);
        Assert.assertEquals(december, back.get(at));
        Assert.assertEquals(december, back.get(strictAt));
    }
}