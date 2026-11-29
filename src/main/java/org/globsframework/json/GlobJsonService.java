package org.globsframework.json;

import org.globsframework.core.metamodel.GlobType;

/**
 * The precompiled JSON path: one serializer per type, built once and cached, then reused. Faster than
 * {@link GSonUtils} for repeated encodes of the same type, and the only path that honours a
 * {@link ToStringFieldJsonSerializer} registered on a field and the {@code JsonFlatten} annotations.
 * <pre>{@code
 * GlobJsonService service = new JsonSerializerServiceImpl();   // keep one instance: it caches per type
 * GlobJson json = service.get(Order.TYPE);
 * json.write(order, writer);
 * Glob back = json.read(reader);
 * }</pre>
 */
public interface GlobJsonService {

    /**
     * @return the reader/writer of that type, built on first use
     */
    GlobJson get(GlobType type);
}
