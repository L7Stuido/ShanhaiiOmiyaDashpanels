package com.shanhaii.dashpanels.reverser.traction;

import net.minecraft.nbt.CompoundTag;

/** Fixed-volume, saturated mixture. SI, except gauge kPa, kJ, kN and kg. */
public final class SteamPlant {
    double boreMm;
    double strokeMm;
    double wheelMm;
    double cylinders;
    double boilerM3;
    double metalKjK;
    double reliefKpa;
    double adhesiveT;
    double fireCapacityKg;
    double maxCutoff;
    double maxSteamKgS;
    double coalKjKg;
    double efficiency;
    private double swept, circumference;
    // Saturation data at absolute pressures 0.1 to 2.6 MPa. Linear interpolation in each interval.
    private static final double[] PRESSURES = {0,100,300,500,700,900,1100,1300,1500,1900,2500};
    private static final double[] TEMP = {99.6,120.2,143.6,158.8,170.4,179.9,188,195,201.4,212.4,226};
    private static final double[] VAPOUR = {.59,1.13,2.16,3.17,4.16,5.15,6.13,7.10,8.08,10.0,13.0};
    private static final double[] LIQUID = {959,943,923,909,897,887,878,870,863,850,830};
    private static final double[] ENTHALPY = {2675,2706,2738,2756,2769,2777,2783,2789,2792,2798,2802};
    private double mass, energy;
    double pressure, level, fire, steamKg, cylinder, exhaust, slip, force;
    boolean safety, injecting;
    public final Stores onboard = new Stores();

    public static final class Stores {
        public double coal, water;
        public void load(CompoundTag n) {
            coal = number(n,"coal_kg",0,100000);
            water = number(n,"water_kg",0,100000);
        }
        public CompoundTag save() {
            var n = new CompoundTag();
            n.putDouble("coal_kg",coal);
            n.putDouble("water_kg",water);
            return n;
        }
    }

    private static double number(CompoundTag tag, String key, double fallback, double max) {
        double value = tag.getDouble(key);
        return tag.contains(key,99) && Double.isFinite(value) ? Math.clamp(value,0,max) : fallback;
    }

    public SteamPlant() { load(new CompoundTag()); }

    public void load(CompoundTag tag) {
        boreMm = Math.max(50, number(tag,"bore_mm",500,2000));
        strokeMm = Math.max(50, number(tag,"stroke_mm",600,3000));
        wheelMm = Math.max(100, number(tag,"wheel_mm",1750,5000));
        cylinders = Math.max(1, number(tag,"cylinders",2,16));
        boilerM3 = Math.max(0.1, number(tag,"boiler_m3",9,150));
        metalKjK = Math.max(10, number(tag,"metal_kj_k",3500,50000));
        reliefKpa = Math.max(100, number(tag,"relief_kpa",1500,2450));
        adhesiveT = Math.max(1, number(tag,"adhesive_t",60,500));
        fireCapacityKg = Math.max(1, number(tag,"fire_capacity_kg",500,20000));
        maxCutoff = Math.max(0.05, number(tag,"max_cutoff",0.75,1));
        maxSteamKgS = Math.max(0.01, number(tag,"max_steam_kg_s",8,200));
        coalKjKg = Math.max(100, number(tag,"coal_kj_kg",26500,55000));
        efficiency = Math.max(0.01, number(tag,"efficiency",0.69,1));
        cylinders = Math.rint(cylinders);
        circumference = Math.PI * wheelMm / 1000;
        swept = cylinders * Math.PI * boreMm * boreMm * strokeMm / 2e9;
        pressure = number(tag,"pressure_kpa",1400,2500);
        level = number(tag,"water_level",.68,1);
        fire = number(tag,"fire_kg",Math.min(260,fireCapacityKg),fireCapacityKg);
        onboard.load(tag);
        double initial = boilerM3 * (level * at(LIQUID,pressure) + (1-level) * at(VAPOUR,pressure));
        mass = number(tag,"mass_kg",initial,boilerM3*960);
        energy = number(tag,"energy_kj",equilibrium(pressure),15000000);
        solve();
    }

    public CompoundTag save() {
        var tag = onboard.save();
        tag.putDouble("pressure_kpa",pressure);
        tag.putDouble("water_level",level);
        tag.putDouble("fire_kg",fire);
        tag.putDouble("mass_kg",mass);
        tag.putDouble("energy_kj",energy);
        tag.putDouble("bore_mm",boreMm);
        tag.putDouble("stroke_mm",strokeMm);
        tag.putDouble("wheel_mm",wheelMm);
        tag.putDouble("cylinders",cylinders);
        tag.putDouble("boiler_m3",boilerM3);
        tag.putDouble("metal_kj_k",metalKjK);
        tag.putDouble("relief_kpa",reliefKpa);
        tag.putDouble("adhesive_t",adhesiveT);
        tag.putDouble("fire_capacity_kg",fireCapacityKg);
        tag.putDouble("max_cutoff",maxCutoff);
        tag.putDouble("max_steam_kg_s",maxSteamKgS);
        tag.putDouble("coal_kj_kg",coalKjKg);
        tag.putDouble("efficiency",efficiency);
        return tag;
    }

    private static double at(double[] values,double p) {
        int i=1;
        while(i<PRESSURES.length-1 && p>PRESSURES[i]) i++;
        return values[i-1] + (values[i]-values[i-1]) * (p-PRESSURES[i-1]) / (PRESSURES[i]-PRESSURES[i-1]);
    }

    private double fill(double p) {
        double density = at(VAPOUR,p);
        return Math.clamp((mass/boilerM3-density)/(at(LIQUID,p)-density),0,1);
    }

    private double equilibrium(double p) {
        double steam = Math.min(mass, boilerM3 * (1-fill(p)) * at(VAPOUR,p));
        double water = mass-steam;
        double vapourEnergy = at(ENTHALPY,p) - (p+100)/at(VAPOUR,p);
        return (metalKjK + water*4.25)*at(TEMP,p) + steam*vapourEnergy;
    }

    private void solve() {
        double low=0, high=2500;
        for(int i=0;i<22;i++){
            double mid=(low+high)*.5;
            if(equilibrium(mid)<energy) low=mid;
            else high=mid;
        }
        pressure=low;
        level=fill(pressure);
        steamKg=Math.min(mass,(1-level)*boilerM3*at(VAPOUR,pressure));
    }

    record Inputs(double regulator,double travel,double speed,double gripKN,boolean whistle,boolean drain,
                  boolean autoFire,boolean shovel,boolean injector,boolean blower) {}

    static double cutoff(double travel) { return .75*Math.abs(travel); }

    void step(Inputs in,Stores tank,double dt) {
        boolean safe = level>.12;
        boolean feed = in.autoFire ? fire<fireCapacityKg*.5 && pressure<reliefKpa-50 : in.shovel;
        if(safe && feed) {
            double coal = Math.min(Math.min(tank.coal,fireCapacityKg-fire),dt*(in.autoFire?.85:3));
            tank.coal-=coal;
            fire+=coal;
        }
        double draught = .05 + .52*exhaust + (in.blower || in.autoFire && pressure<reliefKpa*.83 ? .17 : 0);
        double burn = Math.min(fire,dt*draught*Math.clamp(fire/140,0,1));
        fire-=burn;
        double heat = safe ? burn*coalKjKg*efficiency : 0;
        energy=Math.max(0,energy + heat - dt*(120+.24*pressure));
        safety=pressure>=reliefKpa || safety && pressure>reliefKpa-35;
        injecting=(in.autoFire ? level<.63 : in.injector) && level<.9 && pressure>250 && tank.water>0;
        double water = injecting ? Math.min(tank.water,dt*4.0) : 0;
        double available = Math.min(steamKg*.12,dt*maxSteamKgS) * Math.clamp(pressure/200,0,1);
        double aux = dt*((safety?5:0)+(in.whistle?.32:0)+.018)+water*.05;
        double supply = Math.max(0,available-aux);
        double fraction = maxCutoff*Math.abs(in.travel);
        double opening = safe && fraction>0 ? in.regulator : 0;
        double turns = (Math.abs(in.speed)+Math.abs(slip))/circumference;
        double demand = opening * swept * fraction * at(VAPOUR,pressure) * (turns+.05) * dt;
        double delivered = Math.min(demand,supply);
        double flow = demand>0 ? delivered/demand : 0;
        cylinder = pressure * opening * flow * (in.drain?.70:.93);
        double mean = fraction>0 ? cylinder*fraction*(1-Math.log(fraction))*.84 : 0;
        double effort = mean*swept/circumference;
        force = Math.min(effort,in.gripKN);
        double excess = Math.max(0,effort-in.gripKN);
        slip = Math.copySign(Math.min(12,excess*.12),in.travel);
        exhaust = turns>.001 ? opening*flow : 0;
        double used = Math.min(mass,delivered+Math.min(aux,available));
        tank.water-=water;
        mass+=water-used;
        energy=Math.max(0,energy + water*84 - used*at(ENTHALPY,pressure));
        solve();
    }
}
