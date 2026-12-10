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

        System.out.println("TESTS: "+pass+" pass, "+fail+" fail");
        if(fail>0) System.exit(1);
    }
}
