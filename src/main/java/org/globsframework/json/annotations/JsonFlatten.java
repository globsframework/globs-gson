package org.globsframework.json.annotations;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.Key;
import org.globsframework.core.model.KeyBuilder;

/**
 * On a type: its JSON object has free keys (data, not field names), collected into the field annotated
 * {@link JsonFlattenTargetArray}. {@code {"a":"1","b":"2"}} reads as an array of entries whose
 * {@link JsonFlattenAttribute} field is the key and whose {@link JsonFlattenTargetAttribute} field is the
 * value (an entry type itself annotated {@code JsonFlatten} gives nested objects).
 * <p>
 * Honoured by {@code GlobJsonService} only. Ordinary fields of a {@code JsonFlatten} type are read but not
 * written back.
 */
public class JsonFlatten {
    public static final GlobType TYPE;

    public static final Key UNIQUE_KEY;
    public static final Glob UNIQUE_GLOB;

    static {
        GlobTypeBuilder typeBuilder = GlobTypeBuilderFactory.create("JsonFlatten");
        TYPE = typeBuilder.build();
        UNIQUE_KEY = KeyBuilder.newEmptyKey(TYPE);
        UNIQUE_GLOB = TYPE.instantiate();
    }
}
