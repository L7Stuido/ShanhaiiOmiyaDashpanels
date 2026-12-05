package com.shanhaii.couplingsmoke;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.compat.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.SignalSection;
import jp.omiyalab.omiyasignals.model.StationZone;
import jp.omiyalab.omiyasignals.model.ZonePoint;
import jp.omiyalab.omiyasignals.rail.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("drive_validation_smoke")
@PrefixGameTestTemplate(false)
public class SignalIntervalSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void preview_survives_unrelated_map_changes(GameTestHelper h) throws Exception {
        var graph = new TrackGraph();
        var a=node(h,graph,600,600);
        var bend=node(h,graph,610,615);
        var b=node(h,graph,620,600);
        var c=node(h,graph,640,600);
        connect(graph,a,bend); connect(graph,bend,b); connect(graph,b,c);
        Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            var snapshots=new RailSnapshotService();
            snapshots.rebuildTopology();
            var data=new DispatchSavedData();
            var api=new jp.omiyalab.omiyasignals.web.OmiyaWebServer(h.getLevel().getServer(),
                    new jp.omiyalab.omiyasignals.config.OmiyaConfig(),data,snapshots,new StationRouteService());
            var handler=Arrays.stream(api.getClass().getDeclaredMethods()).filter(m->m.getName().equals("handleApi")).findFirst().orElseThrow();
            handler.setAccessible(true);
            var endpoints=new com.google.gson.JsonArray();
            for(String id:List.of(RailIds.node(a),RailIds.node(b),RailIds.edge(b,c)+"#413000000")) endpoints.add(id);
            var request=new com.google.gson.JsonObject();
            request.add("endpointIds",endpoints);
            request.addProperty("direction","down");
            request.addProperty("name","preview regression");
            request.addProperty("topologyRevision",snapshots.topologyRevision()-1);
            var url=java.net.URI.create("/api/v1/signal-intervals");
            var preview=(String)handler.invoke(api,java.net.URI.create(url+"/preview"),"POST",
                    request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),null);
            var result=com.google.gson.JsonParser.parseString(preview).getAsJsonObject();
            request.add("previewKey",result.get("previewKey"));
            request.add("topologyRevision",result.get("topologyRevision"));
            connect(graph,node(h,graph,880,880),node(h,graph,900,880));
            var saved=(String)handler.invoke(api,url,"POST",request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),null);
            var sectionId=UUID.fromString(com.google.gson.JsonParser.parseString(saved).getAsJsonObject()
                    .getAsJsonObject("signalSection").get("id").getAsString());
            var section=data.getSignalSection(sectionId);
            check(snapshots.topologyRevision()!=request.get("topologyRevision").getAsLong() && section.edgeIds().size()==3,
                    "a revision change away from the selected three endpoints allows the previewed path to save");
            var shortcut=node(h,graph,610,600);
            connect(graph,a,shortcut); connect(graph,shortcut,b);
            request.addProperty("id",sectionId.toString());
            try {
                handler.invoke(api,url,"POST",request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),null);
                throw new AssertionError("same-count local reroute should require a new preview");
            } catch(java.lang.reflect.InvocationTargetException failure) {
                check(failure.getCause() instanceof jp.omiyalab.omiyasignals.web.ApiException e && e.status()==409
                        && data.getSignalSection(sectionId).equals(section),"local reroute gives 409 and preserves the saved section");
            }
        } finally { Create.RAILWAYS.trackNetworks.remove(graph.id); }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void fractional_branched_intervals(GameTestHelper h) {
        var graph = new TrackGraph();
        var nodes = new ArrayList<TrackNode>();
        for (int[] xz : List.of(new int[]{10,0},new int[]{20,0},new int[]{30,0},new int[]{30,5},
                new int[]{22,8},new int[]{24,10},new int[]{28,0},new int[]{60,0})) {
            var node = new TrackNode(new TrackNodeLocation(xz[0],64,xz[1]).in(h.getLevel()),
                    TrackGraph.nextNodeId(),new Vec3(0,1,0));
            graph.addNode(node);
            nodes.add(node);
        }
        TrackEdge stem = connect(graph,nodes.get(0),nodes.get(1));
        TrackEdge top = connect(graph,nodes.get(1),nodes.get(2));
        TrackEdge arm = connect(graph,nodes.get(1),nodes.get(3));
        connect(graph,nodes.get(1),nodes.get(4)); // loop attached at just one vertex
        connect(graph,nodes.get(4),nodes.get(5)); connect(graph,nodes.get(5),nodes.get(1));
        connect(graph,nodes.get(1),nodes.get(6)); connect(graph,nodes.get(6),nodes.get(2)); // through detour
        String id = RailIds.edge(stem), root = id+"#400000000";
        List<String> ends = List.of(root, RailIds.node(nodes.get(2)), RailIds.node(nodes.get(3)));
        var service = new SignalSectionService();
        var data = new DispatchSavedData();
        Create.RAILWAYS.trackNetworks.put(graph.id,graph);
        try {
            service.rebuildTopology();
            var up = service.configure(new SignalSection(UUID.randomUUID(), "fork", "up", root, ends.getLast(),
                    List.of(), false, ends, "东线", "#8455CC"), data);
            check(up.edgeIds().size()==3 && up.edgeIds().containsAll(List.of(id,RailIds.edge(arm),RailIds.edge(top))),
                    "shortest paths include the fork arms, exclude equal-length alternate and attached loop");
            var down = service.configure(UUID.randomUUID(),"return","down",ends,false,data);
            var neighbor = service.configure(UUID.randomUUID(),"before","up",List.of(id+"#100000000",root),false,data);
            var editable = data;
            rejects(() -> service.configure(up.id(),"overlap","up",List.of(id+"#200000000",id+"#500000000"),false,editable));
            rejects(() -> service.configure(up.id(),"broken","up",List.of(root,RailIds.node(nodes.get(7))),false,editable));
            rejects(() -> service.configure(up.id(),"duplicate","up",List.of(root,root),false,editable));
            var legacy = new SignalSection(UUID.randomUUID(),"legacy","up",RailIds.node(nodes.get(1)),RailIds.node(nodes.get(4)),
                    List.of(RailIds.edge(nodes.get(1),nodes.get(4))), false);
            data.putSignalSection(legacy);
            var registries = h.getLevel().registryAccess();
            var tag = data.save(new CompoundTag(),registries);
            for (var raw : tag.getList("SignalSections",10)) if (((CompoundTag)raw).getUUID("Id").equals(legacy.id())) {
                var old = (CompoundTag)raw;
                old.remove("Endpoints"); old.remove("Group"); old.remove("Color");
            }
            data = DispatchSavedData.factory().deserializer().apply(tag,registries);
            check(data.getSignalSection(up.id()).shortestPaths() && data.getSignalSection(up.id()).endpointIds().equals(ends), "ordered endpoints survive persistence and rejected edits");
            service.rebuildTopology();
            service.refresh(data,List.of());
            check(service.views().stream().anyMatch(v->v.id().equals(legacy.id()) && v.valid()), "legacy node-only save reloads");
            check(service.views().stream().anyMatch(v -> v.id().equals(up.id()) && v.group().equals("东线") && v.color().equals("#8455CC")),
                    "reloaded dispatch view preserves the interval marking");
            check(data.getSignalSection(legacy.id()).group().isEmpty() && data.getSignalSection(legacy.id()).color().equals(SignalSection.DEFAULT_COLOR),
                    "unmarked legacy intervals receive defaults");
            checkStationOwnership(graph, stem, service, data, neighbor.id(), up.id());
            String ahead=RailIds.node(nodes.get(1)), back=RailIds.node(nodes.get(0));
            check(ahead.compareTo(back)>0, "fixture stem increases canonically");
            check(match(service,id,ahead,.35).equals(neighbor.id()) && match(service,id,ahead,.4).equals(up.id())
                    && match(service,id,back,.8).equals(down.id()), "directed handoff at shared cut and reversed range");
            check(match(service,id,ahead,.05)==null, "outside the sub-edge has no authority");
            var car = new PhysicalTrainView("car",UUID.randomUUID(),"","","","",false,"minecraft:overworld",0,0,0,0,
                    id,ahead,id,0,0,0,0,0,0,List.of(),Set.of(),Set.of(id),Map.of(id,new TrainOccupancy.Extent(.21,.32)));
            service.refresh(data,List.of(car));
            check(service.power(neighbor.id())==9 && service.power(up.id())==0, "only the occupied portion goes red");
            var after = service.configure(UUID.randomUUID(),"after","up",List.of(root,id+"#900000000"),false,new DispatchSavedData());
            var chain = new DispatchSavedData();chain.putSignalSection(neighbor);
            chain.putSignalSection(new SignalSection(after.id(),after.name(),after.direction(),after.startNodeId(),after.endNodeId(),
                    after.edgeIds(),true,after.endpointIds()));
            service.refresh(chain,List.of());
            check(service.power(neighbor.id())==6, "aspect propagates across a shared mid-edge boundary");
            checkShortestLoop(h);
            checkPhysicalTrackLimit(h);
            h.succeed();
        } finally { Create.RAILWAYS.trackNetworks.remove(graph.id); }
    }
    private static StationZone zone(UUID id, List<ZonePoint> polygon) {
        return new StationZone(id, "station", "#5588CC", "东线", "minecraft:overworld", polygon,
                0, 0, 0, 0, List.of(), List.of()).normalized();
    }

    private static void checkStationOwnership(TrackGraph graph, TrackEdge stem, SignalSectionService service, DispatchSavedData data,
                                              UUID partial, UUID crossesBorder) {
        Vec3 a = stem.getPosition(graph, .1), b = stem.getPosition(graph, .4);
        // The interval begins/ends on this rectangle and covers only part of the physical edge.
        double left = Math.min(a.x,b.x), right = Math.max(a.x,b.x), z = a.z;
        var small = zone(UUID.randomUUID(), List.of(new ZonePoint(left,z),new ZonePoint(right,z),
                new ZonePoint(right,z+1),new ZonePoint(left,z+1)));
        var wide = zone(UUID.randomUUID(), List.of(new ZonePoint(left-1,z-1),new ZonePoint(right+1,z-1),
                new ZonePoint(right+1,z+2),new ZonePoint(left-1,z+2)));
        data.putStation(wide); data.putStation(small); service.refresh(data,List.of());
        check(service.views().stream().anyMatch(v -> v.id().equals(partial) && small.id().equals(v.stationId())),
                "a boundary-aligned partial track belongs to the smaller enclosing station");
        check(service.views().stream().anyMatch(v -> v.id().equals(crossesBorder) && v.stationId() == null),
                "a branched interval extending outside the station retains its manual group");
        var moved = zone(small.id(), List.of(new ZonePoint(90,90),new ZonePoint(95,90),new ZonePoint(92,95)));
        data.putStation(moved); service.refresh(data,List.of());
        check(service.views().stream().anyMatch(v -> v.id().equals(partial) && wide.id().equals(v.stationId())),
                "redrawing the station updates membership without changing tracks or intervals");
        data.removeStation(wide.id()); service.refresh(data,List.of());
        check(service.views().stream().anyMatch(v -> v.id().equals(partial) && v.stationId()==null),
                "deleting the enclosing station releases the interval");
        var concave = zone(UUID.randomUUID(), List.of(new ZonePoint(0,0),new ZonePoint(4,0),new ZonePoint(4,4),
                new ZonePoint(2.2,4),new ZonePoint(2.2,1),new ZonePoint(2,1),new ZonePoint(2,4),new ZonePoint(0,4)));
        check(!concave.coversSegment(1,2,3,2) && concave.coversSegment(0,0,4,0) && concave.coversSegment(.5,.5,3.5,.5),
                "a narrow concave gap is outside, while the station boundary and interior are included");
    }

    private static void checkShortestLoop(GameTestHelper h) {
        var graph = new TrackGraph();
        TrackNode a = node(h, graph, 400, 400), b = node(h, graph, 420, 400), c = node(h, graph, 410, 418);
        // The short side is split into several tracks; a two-track alternative is much longer in meters.
        TrackNode ab1 = node(h, graph, 406, 400), ab2 = node(h, graph, 412, 400);
        TrackNode outside = node(h, graph, 415, 530);
        var local = new HashSet<String>();
        for (TrackNode[] pair : List.of(new TrackNode[]{a,ab1}, new TrackNode[]{ab1,ab2}, new TrackNode[]{ab2,b},
                new TrackNode[]{b,c}, new TrackNode[]{c,a})) local.add(RailIds.edge(connect(graph, pair[0], pair[1])));
        connect(graph, a, outside); connect(graph, outside, b);
        TrackNode previous = a;
        for (int i = 0; i < 260; i++) {
            TrackNode next = node(h, graph, 450+i, 450);
            connect(graph, previous, next);
            previous = next;
        }
        connect(graph, previous, c);
        Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            var service = new SignalSectionService();
            service.rebuildTopology();
            List<String> ends = List.of(RailIds.node(a), RailIds.node(b), RailIds.node(c));
            var preview = service.preview(ends);
            check(preview.count()==5 && preview.spans().stream().allMatch(s -> local.contains(s.edgeId())),
                    "all three pairs close the local loop without the 261-track outside path");
            var saved = new DispatchSavedData();
            var section = service.configure(UUID.randomUUID(), "local loop", "up", ends, false, saved);
            check(new HashSet<>(section.edgeIds()).equals(local), "saving uses the same five local tracks as preview");
            var down = service.configure(UUID.randomUUID(), "reverse", "down", ends, false, saved);
            service.rebuildTopology();
            service.refresh(saved,List.of());
            var reverse = service.views().stream().filter(v -> v.id().equals(down.id())).findFirst().orElseThrow().spans();
            check(preview.spans().stream().allMatch(s -> reverse.stream().anyMatch(r -> r.edgeId().equals(s.edgeId()) && r.start()==s.end() && r.end()==s.start())),
                    "down direction reverses every local span on reload");
            var pair = service.configure(UUID.randomUUID(), "two nodes", "up", ends.get(0), ends.get(1),
                    List.of(), false, new DispatchSavedData());
            check(pair.edgeIds().size()==3 && local.containsAll(pair.edgeIds()), "old two-node input also measures length, not track count");
            // All three boundary points now lie halfway along different sides of the local triangle.
            var midpoints = List.of(RailIds.edge(ab1,ab2)+"#500000000", RailIds.edge(b,c)+"#500000000", RailIds.edge(c,a)+"#500000000");
            var partial = service.preview(midpoints);
            check(partial.count()==5 && partial.spans().size()==8, "three interior boundaries close the same local loop");

            // Pre-1.1.126 saves may intentionally cover a longer alternate route.
            var oldEdges = new ArrayList<>(local);
            oldEdges.add(RailIds.edge(a,outside)); oldEdges.add(RailIds.edge(b,outside));
            var old = new SignalSection(UUID.randomUUID(), "old coverage", "up", ends.getFirst(), ends.getLast(), oldEdges, false, ends);
            var oldData = new DispatchSavedData();
            oldData.putSignalSection(old);
            service.refresh(oldData, List.of());
            check(service.views().getFirst().spans().size()==oldEdges.size(), "opening an old save preserves its configured coverage");
        } finally { Create.RAILWAYS.trackNetworks.remove(graph.id); }
    }

    private static TrackNode node(GameTestHelper h, TrackGraph graph, int x, int z) {
        var node = new TrackNode(new TrackNodeLocation(x,64,z).in(h.getLevel()), TrackGraph.nextNodeId(), new Vec3(0,1,0));
        graph.addNode(node);
        return node;
    }

    private static void checkPhysicalTrackLimit(GameTestHelper h) {
        var graph = new TrackGraph();
        var nodes = new ArrayList<TrackNode>();
        for (int i = 0; i <= 257; i++) {
            var node = new TrackNode(new TrackNodeLocation(400+i*2, 64, 50).in(h.getLevel()),
                    TrackGraph.nextNodeId(), new Vec3(0,1,0));
            graph.addNode(node);
            if (i > 0) connect(graph, nodes.getLast(), node);
            nodes.add(node);
        }
        Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            var service = new SignalSectionService();
            service.rebuildTopology();
            String first = RailIds.edge(nodes.get(0), nodes.get(1)) + "#500000000";
            String middle = RailIds.edge(nodes.get(127), nodes.get(128)) + "#200000000";
            var section = service.configure(UUID.randomUUID(), "256 tracks", "up",
                    List.of(first, middle, RailIds.node(nodes.get(256))), false, new DispatchSavedData());
            check(section.edgeIds().size() == 256, "multiple cuts count each physical track only once");
            try {
                service.configure(section.id(), section.name(), "up", List.of(first, middle, RailIds.node(nodes.get(257))),
                        false, new DispatchSavedData());
                throw new AssertionError("257 physical tracks must exceed the interval limit");
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("256"), "the 257th track is rejected by the coverage limit");
            }
        } finally {
            Create.RAILWAYS.trackNetworks.remove(graph.id);
        }
    }

    private static UUID match(SignalSectionService service,String edge,String heading,double at) {
        var signal = service.signalForTrain(new PhysicalSignalSample("test","minecraft:overworld",edge,heading,0,at));
        return signal==null ? null : UUID.fromString(signal.sectionId());
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("expected invalid endpoint selection to be rejected");
    }
    private static TrackEdge connect(TrackGraph g,TrackNode a,TrackNode b) {
        var edge=new TrackEdge(a,b,null,TrackMaterial.ANDESITE);
        g.putConnection(a,b,edge); g.putConnection(b,a,new TrackEdge(b,a,null,TrackMaterial.ANDESITE));
        return edge;
    }
}
