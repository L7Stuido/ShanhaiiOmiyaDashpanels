package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Action;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run;
import com.simibubi.create.content.trains.graph.TrackEdge;
import jp.omiyalab.omiyasignals.rail.RailIds;

/** A change of cab moves the timetable reference through the occupied train at standstill. */
final class TurnbackPath {
    private TurnbackPath() {}

    static int candidate(Run run,String edge,String from) {
        var steps=run.route.steps();
        if (run.step<1 || run.actual.isEmpty() || run.placementBodies==null
                || !run.placementBodies.contains(run.vehicle) || run.instance==null
                || run.returnDirection!=0 || run.reversalTarget!=null || !run.operationStage.isEmpty()
                || steps.get(run.step-1).action()!=Action.REVERSE
                || !run.actual.getLast().id().equals(run.actionId(run.step-1))) return run.step;
        int match=-1;
        for(int i=run.step;i<steps.size();i++) {
            var next=steps.get(i);
            if(edge.equals(next.edgeId()) && from.equals(next.fromNodeId())) {
                if(match!=-1)return run.step;
                match=i;
            }
            // Only generated geometry can be consumed here, never an operator's via or stop.
            if(next.action()!=Action.PASS || !Boolean.TRUE.equals(next.transit()))break;
        }
        return Math.max(run.step,match);
    }

    static int resume(Run run,RailPosition position) {
        if(run.step<1 || run.route.steps().get(run.step-1).action()!=Action.REVERSE)return run.step;
        var current=position.edge();
        int match=candidate(run,RailIds.edge(current),RailIds.node(current.node1));
        if(match==run.step)return run.step;
        // Trace the exact directed prefix back to the booked reversal. No new route is sought.
        var reversed=TrackPath.reversed(position);
        if(reversed==null)return run.step;
        var back=reversed.edge();
        for(int i=match-1;i>=run.step-1;i--) {
            var target=run.route.steps().get(i);
            boolean arrival=i==run.step-1;
            TrackEdge previous=null;
            for(var next:position.graph().getConnectionsFrom(back.node2).values()) {
                if(next.isInterDimensional() || !OperationalPathfinder.canFollow(back,next))continue;
                if(RailIds.edge(next).equals(target.edgeId())
                        && RailIds.node(arrival?next.node1:next.node2).equals(target.fromNodeId())) {
                    previous=next;
                    break;
                }
            }
            if(previous==null)return run.step;
            back=previous;
        }
        return match;
    }
}
