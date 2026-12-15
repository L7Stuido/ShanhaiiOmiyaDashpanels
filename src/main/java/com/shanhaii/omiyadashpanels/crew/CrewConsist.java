package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.dashpanels.reverser.traction.TrainDynamicsSampler;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/** Each car keeps its own Sable storage axes, including cars coupled in reverse. */
record CrewConsist(List<Car> cars, Car head, Car tail) {
    record Car(ServerSubLevel body, ModelSeats model, Direction travel) {
        Vec3 center() { return body.logicalPose().transformPosition(model.anchor().getCenter()); }
    }

    static CrewConsist find(ServerLevel level, ServerSubLevel lead, Direction forward) {
        var axis = new Vector3d(forward.getStepX(),0,forward.getStepZ());
        lead.logicalPose().transformNormal(axis);
        var cars = new ArrayList<Car>();
        Car head = null, tail = null;
        double front = Double.NEGATIVE_INFINITY, back = Double.POSITIVE_INFINITY;
        for (var body : TrainDynamicsSampler.connectedBodies(level,lead)) {
            Direction local = forward;
            if (body!=lead) {
                var travel = new Vector3d(axis);
                body.logicalPose().transformNormalInverse(travel);
                local = Direction.getNearest(travel.x,0,travel.z);
            }
            for (var model : ModelSeats.find(level,body)) {
                var car = new Car(body,model,local);
                cars.add(car);
                if (model.forward==null) continue;
                Vec3 center = car.center();
                double at = axis.dot(center.x,center.y,center.z);
                if (model.forward==local && at>front) {
                    head = car;
                    front = at;
                } else if (model.forward==local.getOpposite() && at<back) {
                    tail = car;
                    back = at;
                }
            }
        }
        return new CrewConsist(cars,head,tail);
    }
}
