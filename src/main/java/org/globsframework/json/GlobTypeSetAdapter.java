package org.globsframework.json;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeResolver;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Gson adapter writing a {@link GlobTypeSet} as a JSON array of type descriptions, and reading it back into
 * new {@code GlobType} instances. {@link GlobsGson#create} registers it; build one yourself only for a
 * non-default option.
 * <p>
 * When reading, a type name met in a field or an annotation is looked up first in the resolver, then among
 * the types of the same document. The types of one document may therefore refer to each other in any order,
 * while a type the resolver already knows ({@code KeyField} and the other annotation
 * types, typically) is reused rather than rebuilt. A name found in neither place fails the read, unless it
 * is an annotation and {@code ignoreUnknownAnnotation} is true.
 * <p>
 * A {@code null} JSON value reads as an empty set; anything other than an array throws.
 */
public class GlobTypeSetAdapter extends TypeAdapter<GlobTypeSet> {
    GlobTypeArrayGsonAdapter globTypeArrayGsonAdapter;
    private boolean forceSort;
    private GlobTypeResolver globTypeResolver;
    private boolean ignoreUnknownAnnotation;

    /**
     * @param forceSort               write each type's annotations sorted by type name, for a stable output
     *                                (tests, diffs); {@code false} keeps the declaration order
     * @param globTypeResolver        finds, by name, the types not described in the document — annotation types
     *                                above all: {@code AllJsonAnnotations.RESOLVER}, chained with your own
     * @param ignoreUnknownAnnotation {@code true} drops, silently, an annotation whose type is found nowhere;
     *                                {@code false} fails the read. With {@code true} and a resolver that does
     *                                not know {@code KeyField}, the rebuilt types lose their key.
     */
    public GlobTypeSetAdapter(boolean forceSort, GlobTypeResolver globTypeResolver, boolean ignoreUnknownAnnotation) {
        this.forceSort = forceSort;
        this.globTypeResolver = globTypeResolver;
        this.ignoreUnknownAnnotation = ignoreUnknownAnnotation;
        globTypeArrayGsonAdapter = new GlobTypeArrayGsonAdapter(forceSort, globTypeResolver, ignoreUnknownAnnotation);
    }

    public void write(JsonWriter out, GlobTypeSet value) throws IOException {
        out.beginArray();
        for (GlobType globType : value.globType) {
            globTypeArrayGsonAdapter.write(out, globType);
        }
        out.endArray();
    }

    public GlobTypeSet read(JsonReader in) throws IOException {
        JsonElement root = JsonParser.parseReader(in);
        if (root == null || root == JsonNull.INSTANCE) {
            return new GlobTypeSet(new GlobType[0]);
        }
        if (!root.isJsonArray()) {
            throw new RuntimeException("array expected got " + root.toString());
        }
        JsonArray asJsonArray = root.getAsJsonArray();
        Map<String, TypeWithJson> typesToRead = new LinkedHashMap<>();
        for (JsonElement jsonElement : asJsonArray) {
            JsonObject jsonType = jsonElement.getAsJsonObject();
            JsonElement jsonKind = jsonType.get(GlobsGson.TYPE_NAME);
            if (jsonKind == null) {
                throw new RuntimeException("Bug missing " + GlobsGson.TYPE_NAME + " attribute in " + asJsonArray.toString());
            }
            String kind = jsonKind.getAsString();
            typesToRead.put(kind, new TypeWithJson(new ReadGlobType(), jsonType));
        }
        GlobTypeGsonDeserializer globTypeGsonDeserializer = new GlobTypeGsonDeserializer(new GlobGSonDeserializer(), name -> {
            final GlobType type = globTypeResolver.findType(name);
            if (type != null) {
                return () -> type;
            }
            final TypeWithJson typeWithJson = typesToRead.get(name);
            return typeWithJson == null ? null : typeWithJson.readGlobType;
        }, ignoreUnknownAnnotation);

        GlobType[] readed = new GlobType[typesToRead.size()];
        int i = 0;
        for (TypeWithJson value : typesToRead.values()) {
            value.readGlobType().init(globTypeGsonDeserializer, value.jsonType);
            readed[i++] = value.readGlobType().globType;
        }
        return new GlobTypeSet(readed);
    }

    record TypeWithJson(ReadGlobType readGlobType, JsonObject jsonType) {

    }

    static class ReadGlobType implements Supplier<GlobType> {
        GlobType globType;

        @Override
        public GlobType get() {
            return globType;
        }

        void init(GlobTypeGsonDeserializer globTypeGsonDeserializer, JsonObject jsonType) {
            globType = globTypeGsonDeserializer.deserialize(jsonType);
        }
    }

}
