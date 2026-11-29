package org.globsframework.json.annotations;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.Key;
import org.globsframework.core.model.KeyBuilder;

/**
 * On a {@code GlobArrayField}: written as a JSON object keyed by the field of the elements annotated
 * {@link JsonValueAsField}, e.g. {@code {"200":{"description":"ok"}}} instead of
 * {@code [{"code":"200","description":"ok"}]}. Honoured by {@code GSonUtils} and {@code GlobJsonService}.
 */
public class JsonAsObject {
    public static final GlobType TYPE;

    public static final Key UNIQUE_KEY;
    public static final Glob UNIQUE_GLOB;

    static {
        GlobTypeBuilder typeBuilder = GlobTypeBuilderFactory.create("JsonAsObject");
        TYPE = typeBuilder.build();
        UNIQUE_KEY = KeyBuilder.newEmptyKey(TYPE);
        UNIQUE_GLOB = TYPE.instantiate();
    }
}
