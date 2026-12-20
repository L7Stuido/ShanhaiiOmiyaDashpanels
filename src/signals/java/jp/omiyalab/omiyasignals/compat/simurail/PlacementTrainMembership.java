package jp.omiyalab.omiyasignals.compat.simurail;

import com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.server.level.ServerLevel;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Uses the same body membership and ticket identity as the physical-train snapshot. */
public final class PlacementTrainMembership {
    private PlacementTrainMembership() { }

    public static Set<UUID> ownedTickets(ServerLevel level,Set<UUID> ownedBodies) {
        Set<UUID> tickets=new HashSet<>(), visited=new HashSet<>();
        if(ownedBodies.isEmpty())return Set.of();
        for(var responder:ControllerTrainIdentity.all()) {
            if(responder==null||responder.isRemoved()||responder.getLevel()!=level)continue;
            var body=Sable.HELPER.getContaining(responder);
            if(body==null||body.isRemoved()||!ownedBodies.contains(body.getUniqueId())||visited.contains(body.getUniqueId()))continue;
            var consist=SimurailConsist.of(body,responder);
            // Never exempt a train just because its cab or one car belongs to this job.
            if(!consist.bodies().isEmpty()&&consist.bodies().stream().allMatch(b->ownedBodies.contains(b.getUniqueId()))) {
                tickets.add(consist.ticketOwner());
                consist.bodies().forEach(b->visited.add(b.getUniqueId()));
            }
        }
        return Set.copyOf(tickets);
    }
}
