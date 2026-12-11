package org.globsframework.json;

import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.fields.*;
import org.globsframework.core.model.Glob;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Several {@link GlobType} descriptions travelling together as one JSON array: what
 * {@link GSonUtils#encodeGlobType(GlobType)} writes and {@link GSonUtils#decodeGlobType} reads.
 * <p>
 * A type rarely stands alone: its nested Glob types ({@code GlobField}, {@code GlobArrayField}, unions) and
 * the types of its annotations are types too. {@link #export(GlobType)} collects all of them, the root first,
 * so that the receiving side can rebuild the root without knowing any of them.
 * <p>
 * To send several unrelated types in one document, use the Gson of {@link GlobsGson} directly; its adapter
 * ({@link GlobTypeSetAdapter}) is registered for this class:
 * <pre>{@code
 * Gson gson = GlobsGson.create(AllJsonAnnotations.RESOLVER);
 * String json = gson.toJson(new GlobTypeSet(new GlobType[]{Order.TYPE, Customer.TYPE}));
 * GlobType[] types = gson.fromJson(json, GlobTypeSet.class).globType;   // same order, new instances
 * }</pre>
 * A set built with the constructor contains exactly the given types: a type referenced by one of them (a
 * nested type, an annotation type) must be in the array too, or be known to the resolver of the reading
 * side.
 */
public class GlobTypeSet {
    /**
     * The types, in the order they are written; after a read, the rebuilt types in the order of the document.
     */
    public final GlobType[] globType;

    public GlobTypeSet(GlobType[] globType) {
        this.globType = globType;
    }

    /**
     * The given type followed by every type it depends on, transitively: the target types of its
     * {@code GlobField}, {@code GlobArrayField}, {@code GlobUnionField} and {@code GlobArrayUnionField}, and the
     * types of the annotations on the type and on its fields. Each type appears once; {@code globType} is
     * always at index 0, which is the one {@code decodeGlobType} returns.
     */
    public static GlobTypeSet export(GlobType globType) {
        Set<GlobType> types = new LinkedHashSet<>();
        add(globType, types);
        GlobType[] globTypes = new GlobType[types.size()];
        types.remove(globType);
        globTypes[0] = globType;
        int i = 1;
        for (GlobType type : types) {
            globTypes[i++] = type;
        }
        return new GlobTypeSet(globTypes);
    }

    private static void add(GlobType globType, Set<GlobType> types) {
        if (!types.add(globType)) {
            return;
        }
        globType.streamAnnotations().map(Glob::getType).forEach(t -> add(t, types));
        Field[] fields = globType.getFields();
        for (Field field : fields) {
            field.streamAnnotations().map(Glob::getType).forEach(t -> add(t, types));
            if (field instanceof GlobArrayField<?> arrayField) {
                add(arrayField.getTargetType(), types);
            }
            if (field instanceof GlobField<?> globField) {
                add((globField).getTargetType(), types);
            }
            if (field instanceof GlobUnionField) {
                Collection<GlobType> subType = ((GlobUnionField) field).getTargetTypes();
                for (GlobType type : subType) {
                    add(type, types);
                }
            }
            if (field instanceof GlobArrayUnionField) {
                Collection<GlobType> subType = ((GlobArrayUnionField) field).getTargetTypes();
                for (GlobType type : subType) {
                    add(type, types);
                }
            }
        }
    }
}
