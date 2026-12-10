import com.sifat.sboost.*;
import java.util.*;

public class TestMain {
    static int pass=0, fail=0;
    static void eq(Object got, Object want, String name){
        if (Objects.equals(got,want)) { pass++; }
        else { fail++; System.out.println("FAIL "+name+": got="+got+" want="+want); }
    }
    static void isTrue(boolean b,String name){ eq(b,true,name); }

    public static void main(String[] a){
        // ---- FPS framestats
        long now = 100_000_000_000L;
        StringBuilder sb=new StringBuilder();
        sb.append("---PROFILEDATA---\nFlags,IntendedVsync,Vsync,FrameCompleted,DequeueBufferDuration\n");
        for(int i=0;i<60;i++){ long t=now-990_000_000L+i*16_600_000L; sb.append("0,1,2,").append(t).append(",3\n"); }
        sb.append("0,1,2,").append(now-5_000_000_000L).append(",3\n"); // old frame excluded
        eq(FpsMeter.parseFramestats(sb.toString(),now),60,"framestats 60fps");
        eq(FpsMeter.parseFramestats("no data",now),-1,"framestats empty");
        eq(FpsMeter.parseFramestats(sb.toString(),now+10_000_000_000L),0,"framestats static=0");
        // column order change
        String reordered="Flags,FrameCompleted,Vsync\n0,"+(now-1000)+",2\n0,"+(now-2000)+",2\n";
        eq(FpsMeter.parseFramestats(reordered,now),2,"framestats reordered cols");

        // ---- SurfaceFlinger latency
        StringBuilder sf=new StringBuilder("16666666\n");
        for(int i=0;i<30;i++){ long p=1_000_000_000L+i*16_666_667L; sf.append(p).append(' ').append(p).append(' ').append(p).append('\n'); }
        eq(FpsMeter.parseSurfaceFlingerLatency(sf.toString()),60,"sf latency 60");
        eq(FpsMeter.parseSurfaceFlingerLatency("16666666\n"),-1,"sf latency period only");

        // ---- Display modes
        String disp="DisplayDeviceInfo{\"Built-in\"}: mSupportedModes=[DisplayModeRecord{mMode={id=1, width=720, height=1600, fps=60.0}}, DisplayModeRecord{mMode={id=2, width=720, height=1600, fps=90.0}}, DisplayModeRecord{mMode={id=3, width=720, height=1600, fps=120.00001}}] refreshRate=120.00001";
        eq(DisplayModes.parseSupportedRates(disp),Arrays.asList(60,90,120),"display rates");
        eq(DisplayModes.maxRate(DisplayModes.parseSupportedRates(disp)),120,"display max");
        eq(DisplayModes.parseSupportedRates("nothing"),Collections.emptyList(),"display none");
        eq(DisplayModes.formatRates(Arrays.asList(60,120)),"60 / 120 Hz","display format");

        // ---- ProcList
        String procs="com.example.app 100000 51200\ncom.example.app 200000 10240\nai.antigem 50000 204800\nsystem_server 1000 99999\nbadline\nUPTIME 3600.50\n";
        ProcList.Result r=ProcList.parse(procs);
        eq(r.entries.size(),2,"proc entries merged+filtered");
        ProcList.Entry e=r.entries.get(0);
        eq(e.pkg,"com.example.app","proc pkg");
        eq(e.rssKb,61440L,"proc rss summed");
        eq(e.runtimeSec,2600L,"proc runtime earliest start");
        eq(ProcList.formatRuntime(3661),"1h 1m","runtime fmt h");
        eq(ProcList.formatRuntime(125),"2m","runtime fmt m");
        eq(ProcList.formatRuntime(30),"30s","runtime fmt s");

        // ---- ZramMath incl overflow
        eq(ZramMath.recommendedGb(4096),3,"zram rec 4GB->3");
        eq(ZramMath.recommendedGb(3584),3,"zram rec 3.5GB->3");
        eq(ZramMath.recommendedGb(8192),6,"zram rec 8GB->6");
        eq(ZramMath.recommendedGb(2048),2,"zram rec 2GB->2");
        eq(ZramMath.recommendedGb(0),0,"zram rec unknown");
        eq(ZramMath.targetBytes(3),3221225472L,"zram bytes 3GB >2^31");
        eq(ZramMath.targetBytes(6),6442450944L,"zram bytes 6GB overflow-safe");
        isTrue(ZramMath.targetBytes(6)>0,"zram bytes positive");
        eq(ZramMath.targetBytes(0),-1L,"zram bytes stock invalid");
        eq(ZramMath.targetBytes(5),-1L,"zram bytes bad option");
        eq(ZramMath.targetBytes(-3),-1L,"zram bytes negative input");
        isTrue(ZramMath.isAboveRecommended(6,4096),"zram above rec");
        isTrue(!ZramMath.isAboveRecommended(3,4096),"zram at rec");

        // ---- ChargeMath
        eq(ChargeMath.currentMa(2_500_000L),2500L,"charge uA->mA");
        eq(ChargeMath.currentMa(2500L),2500L,"charge mA passthrough");
        eq(ChargeMath.currentMa(-1_500_000L),-1500L,"charge negative uA");
        eq(ChargeMath.voltageV(4_350_000L),4.35,"charge uV->V");
        eq(ChargeMath.voltageV(4350L),4.35,"charge mV->V");
        isTrue(Math.abs(ChargeMath.watts(2500,4.35)-10.875)<0.001,"charge watts");
        eq(ChargeMath.watts(0,4.35),-1.0,"charge watts unknown");
        eq(ChargeMath.secondsToFull(2_500_000L,5_000_000L,2500L),3600L,"charge time to full");
        eq(ChargeMath.secondsToFull(-1,5_000_000L,2500L),-1L,"charge time unknown");
        eq(ChargeMath.secondsToFull(5_000_000L,5_000_000L,2500L),0L,"charge already full");

        // ---- Config roundtrip new keys
        SBoostConfig c=SBoostConfig.parse("master_mode=smart\nzram_size_gb=3\npeak_refresh=1\npeak_refresh_hz=120\nbg_alert=0\ncharge_boost=1\napp.ai.antigem=performance\n");
        eq(c.zramSizeGb,3,"cfg zram gb"); eq(c.peakRefresh,true,"cfg peak");
        eq(c.peakRefreshHz,120,"cfg peak hz"); eq(c.bgAlert,false,"cfg bg alert");
        eq(c.chargeBoost,true,"cfg charge boost");
        SBoostConfig c2=SBoostConfig.parse(c.serialize());
        eq(c2.zramSizeGb,3,"cfg roundtrip zram"); eq(c2.peakRefreshHz,120,"cfg roundtrip hz");
        SBoostConfig bad=SBoostConfig.parse("zram_size_gb=99\npeak_refresh_hz=9999\n");
        eq(bad.zramSizeGb,0,"cfg bad zram rejected"); eq(bad.peakRefreshHz,0,"cfg bad hz rejected");
        SBoostConfig def=new SBoostConfig();
        eq(def.peakRefresh,true,"cfg peak default on"); eq(def.bgAlert,true,"cfg alert default on");
        eq(def.chargeBoost,false,"cfg charge boost default off"); eq(def.zramSizeGb,0,"cfg zram default stock");

        SBoostConfig cp=SBoostConfig.parse("charge_priority=1\nchargeapp.com.example.app=block\nchargeapp.ai.antigem=low\nchargeapp.bad pkg=block\nchargeapp.com.x.y=weird\n");
        eq(cp.chargePriority,true,"cfg charge priority on");
        eq(cp.chargeApps.get("com.example.app"),"block","cfg chargeapp block");
        eq(cp.chargeApps.get("ai.antigem"),"low","cfg chargeapp low");
        eq(cp.chargeApps.size(),2,"cfg chargeapp invalid rejected");
        eq(SBoostConfig.parse(cp.serialize()).chargeApps.get("com.example.app"),"block","cfg chargeapp roundtrip");
        eq(new SBoostConfig().chargePriority,false,"cfg charge priority default off");
        // ---- ChargeControl decide (mirror of shell sb_charge_decide)
        eq(ChargeControl.decide(false,true,80,90,true),"resume","bypass unplug resumes");
        eq(ChargeControl.decide(true,true,100,55,false),"stop","bypass stops");
        eq(ChargeControl.decide(true,true,100,19,true),"resume","bypass floor 20 resumes");
        eq(ChargeControl.decide(true,true,100,20,false),"stop","bypass at 20 stops");
        eq(ChargeControl.decide(true,false,80,80,false),"stop","limit reached stops");
        eq(ChargeControl.decide(true,false,80,79,false),"hold","limit hysteresis hold");
        eq(ChargeControl.decide(true,false,80,76,true),"hold","limit hold stopped");
        eq(ChargeControl.decide(true,false,80,75,true),"resume","limit resume 5 below");
        eq(ChargeControl.decide(true,false,100,99,false),"resume","limit 100 off");
        eq(ChargeControl.decide(true,true,70,65,false),"stop","bypass beats limit");
        eq(ChargeControl.decide(true,false,80,-1,false),"stop","unknown cap treated full");
        isTrue(ChargeControl.isValidLimit(85),"limit 85 valid");
        isTrue(!ChargeControl.isValidLimit(75),"limit 75 invalid");

        // ---- charger type cleanup (his real kernel string)
        eq(ChargeControl.prettyChargerType(
            "Fast Unknown SDP DCP CDP ACA C [PD] PD_DRP PD_PPS BrickID"),
            "PD (USB Power Delivery)","charger type PD bracket");
        eq(ChargeControl.prettyChargerType("Unknown SDP [DCP] CDP"),
            "DCP (dedicated charger)","charger type DCP");
        eq(ChargeControl.prettyChargerType("Fast"),"Fast","charger type single");
        eq(ChargeControl.prettyChargerType(""),"","charger type empty");
        eq(ChargeControl.prettyChargerType(null),"","charger type null");

        // ---- FPS new sources
        eq(FpsMeter.parseTotalFrames("Total frames rendered: 12345"),12345L,"total frames parse");
        eq(FpsMeter.parseTotalFrames("nothing"),-1L,"total frames absent");
        eq(FpsMeter.summaryDeltaFps("com.x.y",1000,10000),-1,"summary arm baseline");
        eq(FpsMeter.summaryDeltaFps("com.x.y",1060,11000),60,"summary delta 60fps");
        eq(FpsMeter.summaryDeltaFps("com.x.y",10,12000),-1,"summary counter reset re-arms");
        eq(FpsMeter.pickLayerName("SurfaceView - com.x.y/com.x.y.Main#0\nother","com.x.y"),
            "SurfaceView - com.x.y/com.x.y.Main#0","layer pick");
        eq(FpsMeter.pickLayerName("nothing here","com.x.y"),null,"layer pick none");
        String altCol="Flags,IntendedVsync,SwapBuffers\n0,1,"+(now-1000)+"\n0,1,"+(now-2000)+"\n";
        eq(FpsMeter.parseFramestats(altCol,now),2,"framestats alt column");

        // ---- config bypass/limit roundtrip
        SBoostConfig cb=SBoostConfig.parse("charge_bypass=1\ncharge_limit=85\n");
        eq(cb.chargeBypass,true,"cfg bypass on"); eq(cb.chargeLimit,85,"cfg limit 85");
        eq(SBoostConfig.parse(cb.serialize()).chargeLimit,85,"cfg limit roundtrip");
        eq(SBoostConfig.parse("charge_limit=75\n").chargeLimit,100,"cfg bad limit rejected");
        eq(new SBoostConfig().chargeBypass,false,"cfg bypass default off");
        eq(new SBoostConfig().chargeLimit,100,"cfg limit default 100");


        // ---- Game Mode decide + heads-up restore
        eq(GameMode.decide(true,false,true,"","com.game.x"),"enter","game enter");
        eq(GameMode.decide(true,false,true,"com.game.x","com.game.x"),"stay","game stay");
        eq(GameMode.decide(true,false,true,"com.game.x","com.game.y"),"enter","game switch");
        eq(GameMode.decide(true,false,false,"com.game.x","com.other"),"exit","game exit leave");
        eq(GameMode.decide(false,false,true,"com.game.x","com.game.x"),"exit","game exit disabled");
        eq(GameMode.decide(true,true,true,"com.game.x","com.game.x"),"exit","game exit safe");
        eq(GameMode.decide(true,false,false,"","com.other"),"none","game none");
        eq(GameMode.headsUpRestoreCommand("1"),
            "settings put global heads_up_notifications_enabled 1","headsup restore 1");
        eq(GameMode.headsUpRestoreCommand("0"),
            "settings put global heads_up_notifications_enabled 0","headsup restore 0");
        eq(GameMode.headsUpRestoreCommand("null"),
            "settings delete global heads_up_notifications_enabled","headsup restore null");
        eq(GameMode.headsUpRestoreCommand("junk"),
            "settings delete global heads_up_notifications_enabled","headsup restore junk");

        // ---- config game roundtrip
        SBoostConfig cg=SBoostConfig.parse(
            "game_mode=1\ngame_heads_up=0\ngame_overlay=1\n"
            +"game.com.supercell.clashofclans=1\ngame.bad pkg=1\ngame.com.x.y=0\n");
        eq(cg.gameMode,true,"cfg game on"); eq(cg.gameHeadsUp,false,"cfg game headsup off");
        eq(cg.games.size(),1,"cfg games valid only");
        isTrue(cg.games.contains("com.supercell.clashofclans"),"cfg game pkg");
        eq(SBoostConfig.parse(cg.serialize()).games.size(),1,"cfg game roundtrip");
        eq(new SBoostConfig().gameMode,true,"cfg game default on");
        eq(new SBoostConfig().gameHeadsUp,true,"cfg headsup default on");

        // ---- FPS fg parsing + layers + node
        eq(FpsMeter.parseForeground(
            "topResumedActivity=ActivityRecord{abc u0 com.game.x/.Main t1}"),
            "com.game.x","fg topResumed");
        eq(FpsMeter.parseForeground(
            "mCurrentFocus=Window{abc u0 com.game.y/com.game.y.Main}"),
            "com.game.y","fg currentFocus");
        eq(FpsMeter.parseForeground("nothing"),"","fg none");
        eq(FpsMeter.pickLayers(
            "com.game.x/com.game.x.Main#0\nSurfaceView[com.game.x]#1\nother",
            "com.game.x").get(0),
            "SurfaceView[com.game.x]#1","layers surfaceview first");
        eq(FpsMeter.parseFpsNode("60\n"),60,"fps node 60");
        eq(FpsMeter.parseFpsNode("59.94"),60,"fps node float");
        eq(FpsMeter.parseFpsNode("junk"),-1,"fps node junk");
        eq(FpsMeter.parseFpsNode("9999"),-1,"fps node implausible");
        // pending SF timestamps must not poison the average
        StringBuilder sfp=new StringBuilder("16666666\n");
        for(int i=0;i<30;i++){ long pp=1_000_000_000L+i*16_666_667L;
            sfp.append(pp).append(' ').append(pp).append(' ').append(pp).append('\n'); }
        sfp.append("9223372036854775807 9223372036854775807 9223372036854775807\n");
        eq(FpsMeter.parseSurfaceFlingerLatency(sfp.toString()),60,"sf pending skipped");

        // ---- DeviceInfo parsers
        eq(DeviceInfo.rssiPercent(-50),100,"rssi -50");
        eq(DeviceInfo.rssiPercent(-75),50,"rssi -75");
        eq(DeviceInfo.rssiPercent(-100),0,"rssi -100");
        eq(DeviceInfo.mobilePercent(-70),100,"mobile -70");
        eq(DeviceInfo.mobilePercent(-95),50,"mobile -95");
        int[] wifi=DeviceInfo.parseWifiInfo(
            "mWifiInfo SSID: x, Link speed: 130Mbps, RSSI: -44");
        eq(wifi[0],130,"wifi speed"); eq(wifi[1],-44,"wifi rssi");
        eq(DeviceInfo.parseMobileDbm("mLte=CellSignalStrengthLte: dbm=-95"),
            -95,"mobile dbm");
        eq(DeviceInfo.networkTypeLabel(20),"5G","net 5g");
        eq(DeviceInfo.networkTypeLabel(13),"4G","net 4g");
        eq(DeviceInfo.parseGpuRenderer(
            "GLES: ARM, Mali-G57 MC2, OpenGL ES 3.2 v1.r40"),
            "Mali-G57 MC2","gpu renderer");
        eq(DeviceInfo.zoneTempC(62000),62,"zone milli");
        eq(DeviceInfo.zoneTempC(620),62,"zone deci");
        eq(DeviceInfo.zoneTempC(62),62,"zone plain");
        eq(DeviceInfo.zoneTempC(999000),-1,"zone implausible");
        isTrue(DeviceInfo.isGpuZone("gpu-thermal"),"gpu zone");
        isTrue(DeviceInfo.isCpuZone("cpu-cluster0"),"cpu zone");
        eq(DeviceInfo.thermalStateKey(50,-1,35),"thermal_cool","thermal cool");
        eq(DeviceInfo.thermalStateKey(62,-1,36),"thermal_warm","thermal warm");
        eq(DeviceInfo.thermalStateKey(80,-1,36),"thermal_hot","thermal hot");
        eq(DeviceInfo.percent(50,200),25,"percent");
        eq(DeviceInfo.formatGb(1073741824L),"1.00 GB","format gb");

        System.out.println("TESTS: "+pass+" pass, "+fail+" fail");
        if(fail>0) System.exit(1);
    }
}
