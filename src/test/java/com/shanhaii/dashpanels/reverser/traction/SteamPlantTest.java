package com.shanhaii.dashpanels.reverser.traction;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamPlantTest {
    private static SteamPlant.Inputs running(double sign,boolean horn) {
        return new SteamPlant.Inputs(1,sign,12,140,horn,false,false,false,false,false);
    }

    @Test void volumeAndEnergySurviveReload() {
        var plant=new SteamPlant();
        for(int i=0;i<500;i++)plant.step(running(1,false),plant.onboard,.05);
        var restored=new SteamPlant();
        restored.load(plant.save());
        assertEquals(plant.pressure,restored.pressure,.002);
        assertEquals(plant.level,restored.level,1e-7);
        assertEquals(plant.fire,restored.fire);
        assertTrue(plant.force>0 && plant.force<140);
        assertTrue(plant.fire<260);
    }
    @Test void cutoffNeutralAndSlipAreSigned(){
        var plant=new SteamPlant();
        plant.step(running(0,false),plant.onboard,.05);
        assertEquals(0,plant.force);
        assertEquals(0,plant.cylinder);
        for(int sign:new int[]{1,-1}){
            plant.step(new SteamPlant.Inputs(1,sign,0,15,false,false,false,false,false,false),plant.onboard,.05);
            assertEquals(15,plant.force);
            assertTrue(sign*plant.slip>0);
        }
    }
    @Test void emptyAndLowWaterCutTraction(){
        var plant=new SteamPlant();
        var tag=new CompoundTag();
        tag.putDouble("water_level",.05);
        tag.putDouble("coal_kg",100);
        plant.load(tag);
        for(int i=0;i<200;i++)plant.step(new SteamPlant.Inputs(1,1,0,200,true,true,true,true,false,true),plant.onboard,.05);
        assertEquals(0,plant.force);
        assertEquals(100,plant.onboard.coal);
        assertTrue(plant.fire>=0);
    }
    @Test void whistleAndInjectorUseSharedSteam(){
        var a=new SteamPlant();
        var b=new SteamPlant();
        for(int i=0;i<200;i++){
            a.step(running(1,true),a.onboard,.05);
            b.step(running(1,false),b.onboard,.05);
        }
        assertTrue(a.save().getDouble("mass_kg")<b.save().getDouble("mass_kg"));
        var tank=new SteamPlant.Stores();
        tank.water=1;
        tank.coal=.1;
        for(int i=0;i<100;i++)b.step(new SteamPlant.Inputs(0,0,0,100,false,false,false,true,true,true),tank,.05);
        assertEquals(0,tank.water,1e-8);
        assertEquals(0,tank.coal,1e-8);
        assertEquals(0,b.exhaust);
    }
    @Test void simulatorModeAndSteamAreIndependent(){
        var original=TractionSettings.DEFAULT;
        assertFalse(TractionSettings.load(original.save()).steam());
        assertTrue(original.withSteam(true).withMode(TractionSettings.Mode.FULL).steam());
    }

    @Test void configurableLocomotiveKeepsGeometryAndStores() {
        var settings = new CompoundTag();
        settings.putDouble("wheel_mm",1400);
        settings.putDouble("stroke_mm",660);
        settings.putDouble("boiler_m3",11.4);
        settings.putDouble("cylinders",3);
        settings.putDouble("water_kg",315);
        var plant = new SteamPlant();
        plant.load(settings);
        var copy = new SteamPlant();
        copy.load(plant.save());
        assertEquals(1400,copy.wheelMm);
        assertEquals(660,copy.strokeMm);
        assertEquals(3,copy.cylinders);
        assertEquals(315,copy.onboard.water);
        assertEquals(11.4,copy.boilerM3);
        copy.step(running(1,false),copy.onboard,.05);
        assertTrue(copy.force>0 && Double.isFinite(copy.pressure));
    }

    @Test void malformedSteamInputsStayFinite() {
        var tag = new CompoundTag();
        tag.putDouble("bore_mm",Double.NaN);
        tag.putDouble("wheel_mm",0);
        tag.putDouble("efficiency",Double.POSITIVE_INFINITY);
        var plant = new SteamPlant();
        plant.load(tag);
        assertEquals(500,plant.boreMm);
        assertEquals(.69,plant.efficiency);
        plant.step(running(1,false),plant.onboard,.05);
        assertTrue(Double.isFinite(plant.force));
    }
}
