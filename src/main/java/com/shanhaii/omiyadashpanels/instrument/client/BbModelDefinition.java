package com.shanhaii.omiyadashpanels.instrument.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import com.shanhaii.omiyadashpanels.instrument.*;
import com.shanhaii.omiyadashpanels.instrument.client.Geometry.*;
import org.joml.Quaternionf;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * Immutable, client-side representation of a Blockbench generic model.
 *
 * <p>The parser intentionally accepts the two formats emitted by recent
 * Blockbench versions: cubes in {@code elements[].faces} and polygon meshes in
 * {@code elements[].vertices/faces}.  Outliner references may be names, UUIDs,
 * numeric indexes, or a mixture of those forms.</p>
 */
public final class BbModelDefinition implements AutoCloseable {
    public static final int MAX_ELEMENTS = 4096;
    public static final int MAX_GROUP_DEPTH = 64;
    public static final int MAX_MESH_VERTICES = 8192;
    public static final int MAX_MESH_FACES = 8192;
    public static final int MAX_FACE_VERTICES = 64;

    private static final float PIXEL = 1.0F / 16.0F;
    private static final float COORDINATE_LIMIT = 1_000_000.0F;

    private final List<Element> elements;
    private final List<Node> roots;
    private final Map<String, Node> aliases;
    private final List<TextureSlot> textures;

    private final List<BbAnimation> clips;
    private final Map<String, BbAnimation> clipIndex = new HashMap<>();
    public List<BbAnimation> animations() { return clips; }
    public BbAnimation animation(String id) {
        return clipIndex.get(id);
    }

    private BbModelDefinition(List<Element> elements, List<Node> roots,
                              Map<String, Node> aliases, List<TextureSlot> textures, List<BbAnimation> clips) {
        this.clips = clips;
        for (var clip : clips) {
            if (!clip.unsupported().isEmpty()) continue;
            clipIndex.putIfAbsent(clip.id(), clip);
            clipIndex.putIfAbsent(clip.name(), clip);
        }
        this.elements = List.copyOf(elements);
        this.roots = List.copyOf(roots);
        this.aliases = Map.copyOf(aliases);
        this.textures = List.copyOf(textures);
    }

    /** Parse a JSON document that has already passed the transport size check. */
    public static BbModelDefinition parse(String json) throws IOException {
        if (json == null || json.isBlank()) throw new IOException("empty bbmodel document");
        final JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (RuntimeException exception) {
            throw new IOException("invalid bbmodel JSON", exception);
        }
        if (!parsed.isJsonObject()) throw new IOException("bbmodel root must be an object");
        return parse(parsed.getAsJsonObject());
    }

    /** Parse a Gson object; exposed for small headless parser tests. */
    public static BbModelDefinition parse(JsonObject root) throws IOException {
        Objects.requireNonNull(root, "root");
        JsonArray rawElements = array(root, "elements");
        if (rawElements != null && rawElements.size() > MAX_ELEMENTS) {
            throw new IOException("bbmodel has too many elements");
        }

        List<Element> elements = new ArrayList<>();
        Map<String, Node> aliases = new LinkedHashMap<>();
        if (rawElements != null) {
            for (int i = 0; i < rawElements.size() && elements.size() < MAX_ELEMENTS; i++) {
                JsonElement raw = rawElements.get(i);
                if (!raw.isJsonObject()) continue;
                Element element = Element.parse(raw.getAsJsonObject(), i);
                int index = elements.size();
                elements.add(element);
                // Numeric indexes are used by a few old Generic exports.
                putAlias(aliases, Integer.toString(i), new ElementNode(element));
                putAlias(aliases, Integer.toString(index), new ElementNode(element));
                putAlias(aliases, element.uuid, new ElementNode(element));
                putAlias(aliases, element.id, new ElementNode(element));
                putAlias(aliases, element.name, new ElementNode(element));
            }
        }

        boolean[] referenced = new boolean[elements.size()];
        List<Node> roots = new ArrayList<>();
        JsonArray rawOutliner = array(root, "outliner");
        JsonArray rawGroups = array(root, "groups");
        Map<String, JsonObject> groupCatalog = catalogGroups(rawGroups);
        // Consume referenced catalog groups once. Cycles and repeated references cannot expand the tree.
        if (rawOutliner != null) {
            for (JsonElement child : rawOutliner) {
                Node node = parseOutlinerNode(child, elements, aliases, referenced, groupCatalog, 0);
                if (node != null) roots.add(node);
            }
        } else if (rawGroups != null) {
            for (JsonElement child : rawGroups) {
                Node node = parseOutlinerNode(child, elements, aliases, referenced, groupCatalog, 0);
                if (node != null) roots.add(node);
            }
        }
        // Files without an outliner, and elements omitted from a malformed
        // outliner, still need a visible representation.
        for (int i = 0; i < elements.size(); i++) {
            if (!referenced[i]) roots.add(new ElementNode(elements.get(i)));
        }

        GroupNode rootNode = new GroupNode("root", "root", new float[] {0, 0, 0},
            new float[] {0, 0, 0}, true, roots);
        // "root" is a reserved synthetic alias for the complete model.  A
        // user group with the same display name must not shadow it.
        aliases.put("root", rootNode);
        // Rebuild aliases with the actual group nodes.  Group aliases cannot be
        // known until the recursive outliner has been read.
        for (Node node : roots) collectAliases(node, aliases);
        var clips = BbAnimation.read(root, aliases.keySet());
        return new BbModelDefinition(elements, roots, aliases, TextureSlot.parse(root), clips);
    }

    /** Returns true when an alias resolves to a group or element. */
    public boolean hasAlias(String alias) {
        return resolve(alias) != null;
    }

    /** Returns a stable list of group names, useful for editor auto-completion. */
    public record Row(String label, String id) {}
    public List<Row> nodes() {
        List<Row> result = new ArrayList<>();
        for (Node node : roots) appendNode(node, result, "");
        return result;
    }
    private static void appendNode(Node node, List<Row> rows, String indent) {
        if (node instanceof GroupNode group) {
            rows.add(new Row(indent + "▾ " + group.name, group.uuid.isBlank() ? group.name : group.uuid));
            for (Node child : group.children) appendNode(child, rows, indent + "  ");
        } else if (node instanceof ElementNode item) {
            var e = item.element;
            rows.add(new Row(indent + "· " + e.name, e.uuid.isBlank() ? e.name : e.uuid));
        }
    }
    public List<String> groupNames() {
        List<String> names = new ArrayList<>();
        for (Node node : roots) collectGroupNames(node, names);
        return List.copyOf(names);
    }

    @Override public void close() { textures.forEach(TextureSlot::close); }

    public interface Visitor {
        default boolean needsMeshes() { return true; }
        void anchor(String name, String uuid, PoseStack stack, float[] origin);
        void mesh(Mesh mesh, PoseStack stack, String surface);
    }

    public void walk(PoseStack stack, Map<BbAnimation, Double> times, Visitor visitor, java.util.Set<String> surfaces,
                     java.util.Set<String> hidden) {
        stack.pushPose();
        stack.scale(PIXEL,PIXEL,PIXEL);
        for (Node node:roots) walk(node,stack,times,visitor,surfaces,hidden,"");
        stack.popPose();
    }

    private static Quaternionf rotationOf(float[] angles) {
        if (angles[0] == 0 && angles[1] == 0 && angles[2] == 0) return null;
        return new Quaternionf().rotationZYX((float) Math.toRadians(angles[2]),
                (float) Math.toRadians(angles[1]), (float) Math.toRadians(angles[0]));
    }

    private void walk(Node node, PoseStack stack, Map<BbAnimation, Double> times, Visitor visitor,
                      java.util.Set<String> surfaces, java.util.Set<String> hidden, String surface) {
        Element el = node instanceof ElementNode e ? e.element : null;
        GroupNode group = node instanceof GroupNode g ? g : null;
        if (group != null ? !group.enabled : !el.visible) return;
        String name = group != null ? group.name : el.name;
        String uuid = group != null ? group.uuid : el.uuid;
        if (hidden.contains(name) || hidden.contains(uuid)) return;
        if (surfaces.contains(name)) surface = name;
        if (surfaces.contains(uuid)) surface = uuid;
        float[] origin = group != null ? group.origin : el.origin;
        Quaternionf rotation = group != null ? group.baseRotation : el.baseRotation;
        // Samples own their vectors. Only animated nodes need mutable transforms.
        BbAnimation.Sample combined = null;
        for (var entry : times.entrySet()) {
            var pose = entry.getKey().sample(uuid, entry.getValue());
            if (pose == null) pose = entry.getKey().sample(name, entry.getValue());
            if (pose == null) continue;
            if (combined == null) {
                combined = pose;
                float[] base = group != null ? group.rotation : el.rotation;
                combined.rotation().set(base[0] + pose.rotation().x, base[1] + pose.rotation().y, base[2] + pose.rotation().z);
            } else {
                combined.position().add(pose.position());
                combined.rotation().add(pose.rotation());
                combined.scale().mul(pose.scale());
            }
        }
        boolean transformed = combined != null || rotation != null;
        if (transformed) {
            stack.pushPose();
            if (combined != null) {
                var move = combined.position();
                var turn = combined.rotation();
                var scale = combined.scale();
                stack.translate(move.x + origin[0], move.y + origin[1], move.z + origin[2]);
                stack.mulPose(new Quaternionf().rotationZYX((float) Math.toRadians(turn.z),
                        (float) Math.toRadians(turn.y), (float) Math.toRadians(turn.x)));
                stack.scale(scale.x, scale.y, scale.z);
            } else {
                stack.translate(origin[0], origin[1], origin[2]);
                stack.mulPose(rotation);
            }
            stack.translate(-origin[0], -origin[1], -origin[2]);
        }
        visitor.anchor(name, uuid, stack, origin);
        if (group != null) {
            for (Node child : group.children) walk(child, stack, times, visitor, surfaces, hidden, surface);
        } else if (!el.locator && visitor.needsMeshes()) {
            el.visit(this, stack, visitor, surface);
        }
        if (transformed) stack.popPose();
    }

    private Node resolve(String alias) {
        if (alias == null || alias.isBlank() || alias.equalsIgnoreCase("root")) {
            return aliases.get("root");
        }
        Node exact = aliases.get(alias);
        if (exact != null) return exact;
        String lower = alias.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, Node> entry : aliases.entrySet()) {
            if (entry.getValue() instanceof ElementNode && entry.getKey().toLowerCase(Locale.ROOT).equals(lower)) return entry.getValue();
        }
        return null;
    }

    private static void putAlias(Map<String, Node> aliases, String alias, Node node) {
        if (alias != null && !alias.isBlank()) aliases.putIfAbsent(alias, node);
    }

    private static void collectAliases(Node node, Map<String, Node> aliases) {
        if (node instanceof GroupNode group) {
            putAlias(aliases, group.name, group);
            putAlias(aliases, group.uuid, group);
            putAlias(aliases, group.id, group);
            for (Node child : group.children) collectAliases(child, aliases);
        }
    }

    private static void collectGroupNames(Node node, List<String> result) {
        if (!(node instanceof GroupNode group) || group.name.equals("root")) return;
        if (!result.contains(group.name)) result.add(group.name);
        for (Node child : group.children) collectGroupNames(child, result);
    }

    private static Map<String, JsonObject> catalogGroups(JsonArray rawGroups) {
        Map<String, JsonObject> catalog = new LinkedHashMap<>();
        if (rawGroups == null) return catalog;
        for (JsonElement value : rawGroups) {
            if (value == null || !value.isJsonObject()) continue;
            JsonObject object = value.getAsJsonObject();
            String uuid = text(object, "uuid", "");
            if (!uuid.isBlank()) catalog.put(uuid, object);
            String name = text(object, "name", "");
            if (!name.isBlank()) catalog.putIfAbsent(name, object);
        }
        return catalog;
    }

    private static Node parseOutlinerNode(JsonElement raw, List<Element> elements,
                                          Map<String, Node> aliases, boolean[] referenced,
                                          Map<String, JsonObject> groupCatalog, int depth) {
        if (depth > MAX_GROUP_DEPTH || raw == null || raw.isJsonNull()) return null;
        if (raw.isJsonPrimitive()) {
            String key = raw.getAsString();
            Node element = findNode(key, elements, aliases);
            if (element instanceof ElementNode) {
                markReferenced(element, elements, referenced);
                return element;
            }
            JsonObject catalogued = groupCatalog.remove(key);
            if (catalogued != null) {
                return parseOutlinerNode(catalogued, elements, aliases, referenced, groupCatalog, depth + 1);
            }
            return null;
        }
        if (!raw.isJsonObject()) return null;
        JsonObject object = raw.getAsJsonObject();
        JsonArray children = array(object, "children");
        if (children == null) {
            String key = text(object, "uuid", text(object, "id", text(object, "name", "")));
            JsonObject catalogued = groupCatalog.remove(key);
            if (catalogued != null && catalogued != object && array(catalogued, "children") != null) {
                return parseOutlinerNode(catalogued, elements, aliases, referenced, groupCatalog, depth + 1);
            }
            Node node = findNode(key, elements, aliases);
            if (!(node instanceof ElementNode)) return null;
            markReferenced(node, elements, referenced);
            return node;
        }
        JsonObject body = object;
        String uuid = text(object, "uuid", "");
        if (groupCatalog.containsKey(uuid)) {
            JsonObject catalogued = groupCatalog.get(uuid);
            if (catalogued != null) {
                body = mergeGroup(catalogued, object);
            }
        }
        String name = text(body, "name", "Group");
        String id = text(body, "id", "");
        GroupNode group = new GroupNode(name, uuid, id, vector(body, "origin"),
            rotation(body), enabled(body), new ArrayList<>());
        putAlias(aliases, name, group);
        putAlias(aliases, uuid, group);
        putAlias(aliases, id, group);
        for (JsonElement child : children) {
            Node parsed = parseOutlinerNode(child, elements, aliases, referenced, groupCatalog, depth + 1);
            if (parsed != null) group.children.add(parsed);
        }
        return group;
    }

    private static JsonObject mergeGroup(JsonObject catalogued, JsonObject outliner) {
        JsonObject merged = catalogued.deepCopy();
        if (outliner.has("children")) merged.add("children", outliner.get("children"));
        if (outliner.has("name") && text(merged, "name", "").isBlank()) merged.add("name", outliner.get("name"));
        return merged;
    }

    private static Node findNode(String key, List<Element> elements, Map<String, Node> aliases) {
        if (key == null || key.isBlank()) return null;
        Node direct = aliases.get(key);
        if (direct instanceof ElementNode) return direct;
        try {
            int index = Integer.parseInt(key);
            if (index >= 0 && index < elements.size()) return new ElementNode(elements.get(index));
        } catch (NumberFormatException ignored) {
            // UUID/name form; no further action.
        }
        String lower = key.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, Node> entry : aliases.entrySet()) {
            if (entry.getValue() instanceof ElementNode && entry.getKey().toLowerCase(Locale.ROOT).equals(lower)) return entry.getValue();
        }
        return null;
    }

    private static void markReferenced(Node node, List<Element> elements, boolean[] referenced) {
        if (node instanceof ElementNode element) {
            int index = elements.indexOf(element.element);
            if (index >= 0 && index < referenced.length) referenced[index] = true;
        } else if (node instanceof GroupNode group) {
            for (Node child : group.children) markReferenced(child, elements, referenced);
        }
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : null;
    }

    private static String text(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        if (value != null && value.isJsonPrimitive()) {
            try {
                String text = value.getAsString();
                if (text != null && !text.isBlank()) return text;
            } catch (RuntimeException ignored) { }
        }
        return fallback;
    }

    private static boolean enabled(JsonObject object) {
        return bool(object, "visibility", bool(object, "visible", true))
            && bool(object, "export", true);
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()) return fallback;
        try { return value.getAsBoolean(); } catch (RuntimeException ignored) { return fallback; }
    }

    private static float[] vector(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() < 3) {
            return new float[] {0, 0, 0};
        }
        JsonArray array = value.getAsJsonArray();
        return new float[] {number(array.get(0), 0), number(array.get(1), 0), number(array.get(2), 0)};
    }

    private static float[] rotation(JsonObject object) {
        JsonElement value = object.get("rotation");
        if (value == null) return new float[] {0, 0, 0};
        if (value.isJsonArray()) {
            JsonArray array = value.getAsJsonArray();
            if (array.size() >= 3) return new float[] {number(array.get(0), 0), number(array.get(1), 0), number(array.get(2), 0)};
        }
        if (value.isJsonObject()) {
            JsonObject objectValue = value.getAsJsonObject();
            if (objectValue.has("x") || objectValue.has("y") || objectValue.has("z")) {
                return new float[] {number(objectValue, "x", 0), number(objectValue, "y", 0), number(objectValue, "z", 0)};
            }
            float angle = number(objectValue, "angle", 0);
            String axis = text(objectValue, "axis", "y").toLowerCase(Locale.ROOT);
            return switch (axis) {
                case "x" -> new float[] {angle, 0, 0};
                case "z" -> new float[] {0, 0, angle};
                default -> new float[] {0, angle, 0};
            };
        }
        return new float[] {0, 0, 0};
    }

    private static float number(JsonObject object, String key, float fallback) {
        JsonElement value = object.get(key);
        return number(value, fallback);
    }

    private static float number(JsonElement value, float fallback) {
        if (value == null || !value.isJsonPrimitive()) return fallback;
        try {
            float result = value.getAsFloat();
            return finite(result, fallback);
        } catch (RuntimeException ignored) { return fallback; }
    }

    private static float finite(float value, float fallback) {
        return Float.isFinite(value) ? Mth.clamp(value, -COORDINATE_LIMIT, COORDINATE_LIMIT) : fallback;
    }

    private interface Node {}
    private record ElementNode(Element element) implements Node {}
    private static final class GroupNode implements Node {
        private final String name;
        private final String uuid;
        private final String id;
        private final float[] origin;
        private final float[] rotation;
        private final Quaternionf baseRotation;
        private final boolean enabled;
        private final List<Node> children;

        private GroupNode(String name, String uuid, float[] origin, float[] rotation,
                          boolean enabled, List<Node> children) {
            this(name, uuid, "", origin, rotation, enabled, children);
        }

        private GroupNode(String name, String uuid, String id, float[] origin, float[] rotation,
                          boolean enabled, List<Node> children) {
            this.name = name == null || name.isBlank() ? "Group" : name;
            this.uuid = uuid == null ? "" : uuid;
            this.id = id == null ? "" : id;
            this.origin = origin == null ? new float[] {0, 0, 0} : origin;
            this.rotation = rotation == null ? new float[] {0, 0, 0} : rotation;
            this.baseRotation = rotationOf(this.rotation);
            this.enabled = enabled;
            this.children = children == null ? new ArrayList<>() : children;
        }
    }
    private static final class Element {
        private final String name;
        private final String uuid;
        private final String id;
        private final boolean visible;
        private final boolean mesh;
        private final float[] from;
        private final float[] to;
        private final float[] origin;
        private final float[] rotation;
        private final Quaternionf baseRotation;
        private final float inflate;
        private final Map<String, Face> faces;
        private final Map<String, float[]> vertices;
        private final List<MeshFace> meshFaces;

        private Element(String name, String uuid, String id, boolean visible, boolean mesh,
                        float[] from, float[] to, float[] origin, float[] rotation, float inflate,
                        Map<String, Face> faces, Map<String, float[]> vertices, List<MeshFace> meshFaces) {
            this.name = name;
            this.uuid = uuid;
            this.id = id;
            this.visible = visible;
            this.mesh = mesh;
            this.from = from;
            this.to = to;
            this.origin = origin;
            this.rotation = rotation;
            this.baseRotation = rotationOf(rotation);
            this.inflate = inflate;
            this.faces = faces;
            this.vertices = vertices;
            this.meshFaces = meshFaces;
        }

        static Element parse(JsonObject object, int index) {
            String name = text(object, "name", "Element " + (index + 1));
            String uuid = text(object, "uuid", "");
            String id = text(object, "id", "");
            boolean mesh = isMesh(object);
            float[] from = vector(object, "from");
            float[] to = vector(object, "to");
            float[] origin = object.has("origin") ? vector(object, "origin") : midpoint(from, to);
            float[] rotation = rotation(object);
            float inflate = Math.max(0, Math.min(64, number(object, "inflate", 0)));
            Map<String, Face> faces = parseCubeFaces(object.getAsJsonObject("faces"));
            Map<String, float[]> vertices = parseVertices(object.getAsJsonObject("vertices"));
            List<MeshFace> meshFaces = parseMeshFaces(object.getAsJsonObject("faces"));
            var result = new Element(name, uuid, id, enabled(object), mesh, from, to, origin, rotation,
                inflate, faces, vertices, meshFaces);
            result.locator = "locator".equals(text(object,"type",""));
            if(result.locator && object.has("position")) System.arraycopy(vector(object,"position"),0,origin,0,3);
            return result;
        }

        private boolean locator;
        private Mesh baked;
        private void visit(BbModelDefinition model, PoseStack stack, Visitor visitor, String surface) {
            if (baked == null) {
                List<Geometry.Face> faces = new ArrayList<>();
                if (mesh) renderMesh(model,faces);
                else renderCube(model,faces);
                baked = new Mesh(faces);
            }
            // Cubes are in model space. A uniform power-of-two scale can be undone
            // exactly without copying the pose and normal matrices for every cube.
            if (mesh) {
                stack.pushPose();
                stack.translate(origin[0], origin[1], origin[2]);
            }
            stack.scale(16, 16, 16);
            try {
                visitor.mesh(baked, stack, surface);
            } finally {
                if (mesh) stack.popPose();
                else stack.scale(PIXEL, PIXEL, PIXEL);
            }
        }
        private void renderCube(BbModelDefinition model, List<Geometry.Face> output) {
            float minX = from[0] - inflate;
            float minY = from[1] - inflate;
            float minZ = from[2] - inflate;
            float maxX = to[0] + inflate;
            float maxY = to[1] + inflate;
            float maxZ = to[2] + inflate;
            renderCubeFace(model, output, "north", minX, minY, minZ, maxX, maxY, maxZ,
                new float[] {0, 0, 16, 16}, new float[] {0, 0, -1});
            renderCubeFace(model, output, "south", minX, minY, minZ, maxX, maxY, maxZ,
                new float[] {0, 0, 16, 16}, new float[] {0, 0, 1});
            renderCubeFace(model, output, "west", minX, minY, minZ, maxX, maxY, maxZ,
                new float[] {0, 0, 16, 16}, new float[] {-1, 0, 0});
            renderCubeFace(model, output, "east", minX, minY, minZ, maxX, maxY, maxZ,
                new float[] {0, 0, 16, 16}, new float[] {1, 0, 0});
            renderCubeFace(model, output, "up", minX, minY, minZ, maxX, maxY, maxZ,
                new float[] {0, 0, 16, 16}, new float[] {0, 1, 0});
            renderCubeFace(model, output, "down", minX, minY, minZ, maxX, maxY, maxZ,
                new float[] {0, 0, 16, 16}, new float[] {0, -1, 0});
        }

        private void renderCubeFace(BbModelDefinition model, List<Geometry.Face> output, String side, float minX, float minY, float minZ,
                                    float maxX, float maxY, float maxZ, float[] fallbackUv, float[] normal) {
            Face face = faces.get(side);
            if (!faces.isEmpty() && (face == null || face.texture == Integer.MIN_VALUE)) return;
            float[] uv = face == null ? fallbackUv : face.uv;
            TextureSlot texture = model.texture(face == null ? -1 : face.texture);

            float[][] points = cubePoints(side, minX, minY, minZ, maxX, maxY, maxZ);
            float[][] uvs = shiftedUv(uv, face == null ? 0 : face.rotation);
            output.add(texture.face(vertex(points[0],uvs[0],texture),vertex(points[1],uvs[1],texture),
                vertex(points[2],uvs[2],texture),vertex(points[3],uvs[3],texture),normal));
        }

        private void renderMesh(BbModelDefinition model, List<Geometry.Face> output) {
            for (MeshFace face : meshFaces) {
                List<String> ids = face.vertices;
                if (ids.size() < 3) continue;
                TextureSlot texture = model.texture(face.texture);

                List<float[]> points = new ArrayList<>();
                List<float[]> uvs = new ArrayList<>();
                for (String id : ids) {
                    float[] point = vertices.get(id);
                    if (point == null) {
                        points.clear();
                        break;
                    }
                    points.add(point);
                    uvs.add(face.uv(id));
                }
                if (points.size() < 3) continue;
                List<int[]> triangles = triangulate(points);
                for (int[] tri : triangles) {
                    float[] a = points.get(tri[0]);
                    float[] b = points.get(tri[1]);
                    float[] c = points.get(tri[2]);
                    float[] normal = triangleNormal(a, b, c);
                    Vertex last=vertex(c,uvs.get(tri[2]),texture);
                    output.add(texture.face(vertex(a,uvs.get(tri[0]),texture),
                        vertex(b,uvs.get(tri[1]),texture),last,last,normal));
                }
            }
        }
    }

    private static boolean isMesh(JsonObject object) {
        if (object == null) return false;
        String type = text(object, "type", "").toLowerCase(Locale.ROOT);
        if (type.equals("mesh")) return true;
        JsonElement faces = object.get("faces");
        if (object.has("vertices") && faces != null && faces.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : faces.getAsJsonObject().entrySet()) {
                if (entry.getValue() != null && entry.getValue().isJsonObject()
                    && entry.getValue().getAsJsonObject().has("vertices")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static float[][] cubePoints(String side, float minX, float minY, float minZ,
                                        float maxX, float maxY, float maxZ) {
        return switch (side) {
            case "north" -> new float[][] {{maxX, maxY, minZ}, {maxX, minY, minZ}, {minX, minY, minZ}, {minX, maxY, minZ}};
            case "south" -> new float[][] {{minX, maxY, maxZ}, {minX, minY, maxZ}, {maxX, minY, maxZ}, {maxX, maxY, maxZ}};
            case "west" -> new float[][] {{minX, maxY, minZ}, {minX, minY, minZ}, {minX, minY, maxZ}, {minX, maxY, maxZ}};
            case "east" -> new float[][] {{maxX, maxY, maxZ}, {maxX, minY, maxZ}, {maxX, minY, minZ}, {maxX, maxY, minZ}};
            case "up" -> new float[][] {{minX, maxY, minZ}, {minX, maxY, maxZ}, {maxX, maxY, maxZ}, {maxX, maxY, minZ}};
            default -> new float[][] {{minX, minY, maxZ}, {minX, minY, minZ}, {maxX, minY, minZ}, {maxX, minY, maxZ}};
        };
    }

    private static float[][] shiftedUv(float[] uv, int rotation) {
        float[][] base = new float[][] {{uv[0], uv[1]}, {uv[0], uv[3]}, {uv[2], uv[3]}, {uv[2], uv[1]}};
        int shift = Math.floorMod(rotation, 360) / 90;
        float[][] result = new float[4][2];
        for (int i = 0; i < 4; i++) result[i] = base[(i + shift) & 3];
        return result;
    }

    private static Vertex vertex(float[] p,float[] uv,TextureSlot texture) {
        return new Vertex(p[0]*PIXEL,p[1]*PIXEL,p[2]*PIXEL,uv[0]/texture.width,uv[1]/texture.height);
    }
    static void drawFace(VertexConsumer consumer, PoseStack.Pose pose, Geometry.Face face, int light, int overlay, int tint,
                         Vector3f position, Vector3f normal) {
        pose.transformNormal(face.nx(), face.ny(), face.nz(), normal);
        emit(consumer, pose, face.a(), position, normal, light, overlay, tint);
        emit(consumer, pose, face.b(), position, normal, light, overlay, tint);
        emit(consumer, pose, face.c(), position, normal, light, overlay, tint);
        emit(consumer, pose, face.d(), position, normal, light, overlay, tint);
    }
    private static void emit(VertexConsumer consumer, PoseStack.Pose pose, Vertex v, Vector3f position,
                             Vector3f normal, int light, int overlay, int tint) {
        pose.pose().transformPosition(v.x(), v.y(), v.z(), position);
        consumer.addVertex(position.x, position.y, position.z, tint, v.u(), v.v(), overlay, light,
            normal.x, normal.y, normal.z);
    }

    private TextureSlot texture(int index) {
        if (index >= 0 && index < textures.size()) return textures.get(index);
        if (!textures.isEmpty()) return textures.getFirst();
        return TextureSlot.FALLBACK;
    }

    private static int textureIndex(JsonObject object) {
        JsonElement value = object.get("texture");
        if (value == null || value.isJsonNull()) return 0;
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            try { return Integer.parseInt(value.getAsString()); }
            catch (NumberFormatException ignored) { return 0; }
        }
        return (int) number(value, 0);
    }

    private static Map<String, Face> parseCubeFaces(JsonObject object) {
        if (object == null) return Map.of();
        Map<String, Face> result = new HashMap<>();
        for (String side : List.of("north", "south", "west", "east", "up", "down")) {
            JsonElement value = object.get(side);
            if (value != null && value.isJsonObject()) result.put(side, Face.parse(value.getAsJsonObject()));
        }
        return Map.copyOf(result);
    }

    private static Map<String, float[]> parseVertices(JsonObject object) {
        if (object == null) return Map.of();
        Map<String, float[]> result = new LinkedHashMap<>();
        int count = 0;
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (count++ >= MAX_MESH_VERTICES) continue;
            JsonElement raw = entry.getValue();
            if (raw != null && raw.isJsonArray() && raw.getAsJsonArray().size() >= 3) {
                JsonArray value = raw.getAsJsonArray();
                result.put(entry.getKey(), new float[] {number(value.get(0), 0), number(value.get(1), 0), number(value.get(2), 0)});
            } else if (raw != null && raw.isJsonObject()) {
                JsonObject value = raw.getAsJsonObject();
                result.put(entry.getKey(), new float[] {number(value, "x", 0), number(value, "y", 0), number(value, "z", 0)});
            }
        }
        return Map.copyOf(result);
    }

    private static List<MeshFace> parseMeshFaces(JsonObject object) {
        if (object == null) return List.of();
        List<MeshFace> result = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (result.size() >= MAX_MESH_FACES || !entry.getValue().isJsonObject()) continue;
            JsonObject value = entry.getValue().getAsJsonObject();
            JsonElement rawVertices = value.get("vertices");
            if (rawVertices == null || !rawVertices.isJsonArray()) continue;
            List<String> vertices = new ArrayList<>();
            JsonArray array = rawVertices.getAsJsonArray();
            for (int i = 0; i < array.size() && vertices.size() < MAX_FACE_VERTICES; i++) {
                if (array.get(i).isJsonPrimitive()) vertices.add(array.get(i).getAsString());
            }
            if (vertices.size() < 3) continue;
            Map<String, float[]> uv = new LinkedHashMap<>();
            JsonElement rawUv = value.get("uv");
            if (rawUv != null && rawUv.isJsonObject()) {
                for (Map.Entry<String, JsonElement> uvEntry : rawUv.getAsJsonObject().entrySet()) {
                    JsonElement pair = uvEntry.getValue();
                    if (pair != null && pair.isJsonArray() && pair.getAsJsonArray().size() >= 2) {
                        JsonArray p = pair.getAsJsonArray();
                        uv.put(uvEntry.getKey(), new float[] {number(p.get(0), 0), number(p.get(1), 0)});
                    }
                }
            }
            if (value.has("texture") && value.get("texture").isJsonNull()) continue;
            int texture = textureIndex(value);
            result.add(new MeshFace(List.copyOf(vertices), Map.copyOf(uv), texture));
        }
        return List.copyOf(result);
    }

    private static float[] midpoint(float[] a, float[] b) {
        return new float[] {(a[0] + b[0]) * 0.5F, (a[1] + b[1]) * 0.5F, (a[2] + b[2]) * 0.5F};
    }

    private static float[] triangleNormal(float[] a, float[] b, float[] c) {
        Vector3f ab = new Vector3f(b[0] - a[0], b[1] - a[1], b[2] - a[2]);
        Vector3f ac = new Vector3f(c[0] - a[0], c[1] - a[1], c[2] - a[2]);
        Vector3f normal = ab.cross(ac);
        if (normal.lengthSquared() < 1.0e-8F) return new float[] {0, 1, 0};
        normal.normalize();
        return new float[] {normal.x(), normal.y(), normal.z()};
    }

    private static List<int[]> triangulate(List<float[]> points) {
        List<int[]> triangles = new ArrayList<>();
        if (points.size() == 3) {
            triangles.add(new int[] {0, 1, 2});
            return triangles;
        }
        if (points.size() == 4) {
            triangles.add(new int[] {0, 1, 2});
            triangles.add(new int[] {0, 2, 3});
            return triangles;
        }
        for (int i = 1; i + 1 < points.size(); i++) {
            triangles.add(new int[] {0, i, i + 1});
        }
        return triangles;
    }

    private record Face(float[] uv, int texture, int rotation) {
        static Face parse(JsonObject object) {
            float[] uv = new float[] {0, 0, 16, 16};
            JsonElement raw = object.get("uv");
            if (raw != null && raw.isJsonArray() && raw.getAsJsonArray().size() >= 4) {
                JsonArray array = raw.getAsJsonArray();
                uv = new float[] {number(array.get(0), 0), number(array.get(1), 0),
                    number(array.get(2), 16), number(array.get(3), 16)};
            }
            int texture = textureIndex(object);
            int rotation = (int) number(object, "rotation", 0);
            rotation = Math.floorMod(rotation, 360);
            rotation -= rotation % 90;
            return new Face(uv, object.has("texture") && object.get("texture").isJsonNull() ? Integer.MIN_VALUE : texture, rotation);
        }
    }

    private record MeshFace(List<String> vertices, Map<String, float[]> uvByVertex, int texture) {
        float[] uv(String vertex) {
            float[] value = uvByVertex.get(vertex);
            return value == null ? new float[] {0, 0} : value;
        }
    }

}
