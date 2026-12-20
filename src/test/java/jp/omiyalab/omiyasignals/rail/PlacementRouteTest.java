package jp.omiyalab.omiyasignals.rail;

import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlacementRouteTest {
    private static final String WORLD="minecraft:overworld";
    private final UUID station=UUID.randomUUID();
    private final Set<String> reserved=new HashSet<>();
    private final DispatchSavedData data=new DispatchSavedData(){
        @Override public boolean placementBlocks(String dimension, Collection<String> edges) {
            return WORLD.equals(dimension) && !Collections.disjoint(reserved,edges);
        }
    };

    @Test void directAndReverseTravelBothWaitAndCanRetryImmediately(){
        var path=List.of("approach","switch","track");
        reserved.add("switch");
        for (var route:List.of(path,path.reversed())){
            var error=assertThrows(StationRouteService.RouteBlocked.class,
                    ()->StationRouteService.checkPlacement(data,WORLD,station,route,Set.of()));
            assertEquals("switch",error.issue.edge());
            assertEquals("placement",error.issue.owner());
            assertEquals(station.toString(),error.issue.station());
        }
        reserved.clear();
        StationRouteService.checkPlacement(data,WORLD,station,path,Set.of());
    }

    @Test void crossingConflictIsIdentifiedButIndependentRouteAndOtherWorldStayOpen(){
        reserved.add("cross");
        var path=List.of("approach","track");
        var error=assertThrows(StationRouteService.RouteBlocked.class,
                ()->StationRouteService.checkPlacement(data,WORLD,null,path,Set.of("clear","cross")));
        assertEquals("cross",error.issue.edge());
        assertTrue(error.getMessage().contains("交叉"));
        StationRouteService.checkPlacement(data,WORLD,station,path,Set.of("adjacent"));
        StationRouteService.checkPlacement(data,"minecraft:the_end",station,path,Set.of("cross"));
    }

    @Test void bulkResetRetainsOnlyProtectedSwitchAndUnlocksAfterRelease(){
        data.setSwitchRoute("locked","a|b");
        data.setSwitchRoute("free","x|y");
        assertEquals(1,data.resetUnlockedSwitchRoutes("locked"::equals));
        assertEquals("a|b",data.getSwitchRoute("locked"));
        assertNull(data.getSwitchRoute("free"));
        assertEquals(1,data.resetUnlockedSwitchRoutes(node->false));
        assertNull(data.getSwitchRoute("locked"));
    }
}
