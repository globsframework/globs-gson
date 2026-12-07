package org.globsframework.json;

import org.globsframework.core.model.Glob;
import org.globsframework.core.model.MutableGlob;

/**
 * Custom JSON text for one field, registered on it at declaration and honoured by {@link GlobJsonService}
 * only ({@link GSonUtils} ignores it):
 * <pre>{@code
 * AMOUNT = builder.buildField("amount")
 *         .register(ToStringFieldJsonSerializer.class, new ToStringFieldJsonSerializer() {
 *             public String serialize(Glob glob) { return glob.get(Money.AMOUNT) + " EUR"; }
 *             public void deserialize(String value, MutableGlob glob) { glob.set(Money.AMOUNT, value.replace(" EUR", "")); }
 *         })
 *         .asStringField();
 * }</pre>
 * {@code serialize} receives the whole Glob, {@code deserialize} sets the field (or several) on it.
 */
public interface ToStringFieldJsonSerializer {
    String serialize(Glob value);

    void deserialize(String value, MutableGlob glob);
}
