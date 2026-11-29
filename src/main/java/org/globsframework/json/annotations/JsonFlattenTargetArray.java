package org.globsframework.json.annotations;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.Key;
import org.globsframework.core.model.KeyBuilder;

/**
 * On the {@code GlobArrayField} of a {@link JsonFlatten} type that receives the free keys.
 */
public class JsonFlattenTargetArray {
    public static final GlobType TYPE;

    public static final Key UNIQUE_KEY;
    public static final Glob UNIQUE_GLOB;

    static {
        GlobTypeBuilder typeBuilder = GlobTypeBuilderFactory.create("JsonFlattenTargetArray");
        TYPE = typeBuilder.build();
        UNIQUE_KEY = KeyBuilder.newEmptyKey(TYPE);
        UNIQUE_GLOB = TYPE.instantiate();
    }

    private static Glob getUniqueGlob() {
        return UNIQUE_GLOB;
    }
}
