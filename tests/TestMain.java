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


        // ---- v0.1.9 FPS plausibility + smoothing
        isTrue(!FpsMeter.isPlausible(0,true),"fps 0 rejected in game");
        isTrue(!FpsMeter.isPlausible(1,true),"fps 1 rejected in game");
        isTrue(FpsMeter.isPlausible(60,true),"fps 60 ok in game");
        isTrue(FpsMeter.isPlausible(0,false),"fps 0 static ok");
        isTrue(!FpsMeter.isPlausible(-1,false),"fps -1 rejected");
        eq(FpsMeter.rollingAverage(Arrays.asList(60,62,58)),60,"fps rolling avg");
        eq(FpsMeter.rollingAverage(Collections.emptyList()),-1,"fps rolling empty");

        // ---- v0.1.9 network speed
        eq(DeviceInfo.formatSpeed(512),"512 B/s","speed B");
        eq(DeviceInfo.formatSpeed(340*1024),"340 KB/s","speed KB");
        eq(DeviceInfo.formatSpeed(2516582),"2.4 MB/s","speed MB");
        eq(DeviceInfo.speedBytesPerSec(1000,3000,1000),2000L,"speed delta");
        eq(DeviceInfo.speedBytesPerSec(3000,1000,1000),-1L,"speed reset");
        eq(DeviceInfo.speedBytesPerSec(0,1000,50),-1L,"speed dt too small");

        // ---- v0.1.9 config ram boost + fps lock
        SBoostConfig c19=SBoostConfig.parse(
            "ram_boost_auto=1\nram_boost_interval_min=15\n"
            +"fps_lock=1\nfps_lock_hz=90\n");
        eq(c19.ramBoostAuto,true,"cfg ram auto");
        eq(c19.ramBoostIntervalMin,15,"cfg ram interval");
        eq(c19.fpsLock,true,"cfg fps lock");
        eq(c19.fpsLockHz,90,"cfg fps lock hz");
        eq(SBoostConfig.parse(c19.serialize()).fpsLockHz,90,"cfg fps lock roundtrip");
        eq(SBoostConfig.parse("ram_boost_interval_min=7\n").ramBoostIntervalMin,10,"cfg bad interval");
        eq(new SBoostConfig().ramBoostAuto,false,"cfg ram auto default off");
        eq(new SBoostConfig().fpsLock,false,"cfg fps lock default off");

        // ---- v0.1.9 ROM detection
        Map<String,String> mist=new HashMap<>();
        mist.put("ro.build.display.id","MistOS-5.2-warm");
        eq(RomInfo.detect(mist).name,"MistOS","rom mistos display id");
        Map<String,String> lin=new HashMap<>();
        lin.put("ro.lineage.version","22.2-20260101");
        eq(RomInfo.detect(lin).name,"LineageOS","rom lineage");
        eq(RomInfo.detect(lin).version,"22.2","rom lineage version");
        Map<String,String> evo=new HashMap<>();
        evo.put("ro.evolution.version","10.3");
        eq(RomInfo.detect(evo).name,"Evolution X","rom evolution");
        Map<String,String> stock=new HashMap<>();
        stock.put("ro.build.version.release","15");
        eq(RomInfo.detect(stock).display(),"Android 15","rom fallback android");
        Map<String,String> props=RomInfo.parseGetprop(
            "[ro.modversion]: [crDroid-11.0]\n[junk line]\n");
        eq(RomInfo.detect(props).name,"crDroid","rom getprop parse");

        // ---- v0.1.9 protected system apps
        isTrue(SystemApps.isProtected("com.android.systemui","",""),"protected systemui");
        isTrue(SystemApps.isProtected("com.android.settings","",""),"protected settings");
        isTrue(SystemApps.isProtected("com.google.android.gms","",""),"protected gms");
        isTrue(SystemApps.isProtected("com.sifat.sboost","",""),"protected sboost");
        isTrue(SystemApps.isProtected("com.example.launcher","com.example.launcher",""),"protected launcher");
        isTrue(SystemApps.isProtected("com.example.kb","","com.example.kb"),"protected ime");
        isTrue(!SystemApps.isProtected("com.example.bloat","",""),"bloat not protected");
        eq(SystemApps.exportFileName("My App!","com.x.y"),"My_App__com.x.y.apk","export filename");


        // ---- v0.3.4 flasher grouping: common vs advanced/dangerous
        isTrue(Flasher.isCommonPartition("recovery"),"common recovery");
        isTrue(Flasher.isCommonPartition("init_boot"),"common init_boot");
        isTrue(Flasher.isCommonPartition("vbmeta_system"),"common vbmeta_system");
        isTrue(Flasher.isCommonPartition("vbmeta_vendor"),"common vbmeta_vendor");
        isTrue(Flasher.isDangerousPartition("super"),"super dangerous");
        isTrue(Flasher.isDangerousPartition("userdata"),"userdata dangerous");
        isTrue(Flasher.isDangerousPartition("modem"),"modem dangerous");
        isTrue(Flasher.isDangerousPartition("abl"),"abl dangerous");
        isTrue(!Flasher.isDangerousPartition("boot"),"boot not dangerous");
        isTrue(Flasher.isValidPartitionName("vbmeta_system"),"valid name");
        isTrue(!Flasher.isValidPartitionName("../super"),"invalid traversal");
        isTrue(!Flasher.isValidPartitionName("a b"),"invalid space");
        isTrue(!Flasher.isValidPartitionName("a;rm"),"invalid shell");
        // detect parse: slot dedupe, common first, advanced alpha
        Flasher.Device dev = Flasher.parseDeviceOutput(
            "SLOT=_b\nPART=recovery_a:100\nPART=recovery_b:200\n"
            + "PART=boot_b:300\nPART=super:9000\nPART=abl_a:50\n"
            + "PART=abl_b:60\nPART=modem:70\nPART=vbmeta_system_b:80\n");
        eq(dev.slot,"_b","parse slot");
        eq(dev.find("recovery").sizeBytes,200L,"dedupe current slot wins");
        eq(dev.find("abl").sizeBytes,60L,"advanced dedupe slot");
        eq(dev.partitions.get(0).name,"recovery","common first");
        isTrue(Flasher.commonPartitions(dev).size()==3,"common count");
        isTrue(Flasher.advancedPartitions(dev).size()==3,"advanced count");
        eq(Flasher.advancedPartitions(dev).get(0).name,"abl","advanced alpha");
        eq(Flasher.parseDfFreeBytes("/dev/block/dm-1 1000 400 600 40% /sdcard"),
           600L*1024L,"df free parse");
        eq(Flasher.parseDfFreeBytes("junk"),-1L,"df junk");
        eq(Flasher.partitionForKind("recovery"),"recovery","kind recovery");
        eq(Flasher.partitionForKind("rom"),null,"kind rom no partition");
        eq(Flasher.partitionForKind("gapps"),null,"kind gapps no partition");
        eq(Flasher.imgMagicBytes("ANDROID!xxxx".getBytes(),12),"boot","magic boot");
        eq(Flasher.imgMagicBytes("VNDRBOOTxxxx".getBytes(),12),"vendor_boot","magic vendor");
        eq(Flasher.imgMagicBytes("AVB0xxxx".getBytes(),8),"vbmeta","magic vbmeta");
        eq(Flasher.imgMagicBytes(new byte[]{(byte)0xD7,(byte)0xB7,(byte)0xAB,0x1E},4),"dtbo","magic dtbo");
        eq(Flasher.imgMagicBytes("PK\u0003\u0004xxxx".getBytes(),8),"bad","magic zip bad");
        eq(Flasher.imgMagicBytes("<html>xx".getBytes(),8),"bad","magic html bad");
        eq(Flasher.partitionFromBackupName("recovery_a_20261214-151500.img"),"recovery","backup name recovery");
        eq(Flasher.partitionFromBackupName("init_boot_b_20261214-151500.img"),"init_boot","backup name init_boot");
        eq(Flasher.partitionFromBackupName("super_a_20261214-151500.img"),"super","backup name super advanced");
        eq(Flasher.partitionFromBackupName("vbmeta_system_b_20261214-151500.img"),"vbmeta_system","backup name vbmeta_system");
        eq(Flasher.partitionFromBackupName("modem_20261214-151500.img"),"modem","backup name modem unslotted");
        eq(Flasher.partitionFromBackupName("random.img"),null,"backup name no timestamp");
        // ---- device verification (header parse + classify)
        byte[] bootV4 = new byte[64];
        System.arraycopy("ANDROID!".getBytes(),0,bootV4,0,8);
        bootV4[40]=4; // header_version 4 (LE)
        byte[] bootV3 = bootV4.clone(); bootV3[40]=3;
        eq(Flasher.parseImgHeader(bootV4).kind,"boot","hdr boot kind");
        eq(Flasher.parseImgHeader(bootV4).headerVersion,4,"hdr boot v4");
        eq(Flasher.parseImgHeader(bootV4).pageSize,4096,"hdr boot page");
        eq(Flasher.classifyImg(bootV4,bootV4,"boot",1000,2000).kind,
           "cannot","classify header match no codename = cannot");
        byte[] bootWarm = new byte[256];
        System.arraycopy(bootV4,0,bootWarm,0,64);
        System.arraycopy(" warm_global ".getBytes(),0,bootWarm,100,13);
        eq(Flasher.classifyImg(bootWarm,bootV4,"boot",1000,2000).kind,
           "verified","classify codename+header = verified");
        eq(Flasher.classifyImg(bootV3,bootV4,"boot",1000,2000).kind,
           "mismatch","classify header version mismatch blocked");
        eq(Flasher.classifyImg(bootV4,bootV4,"vbmeta",1000,2000).kind,
           "mismatch","classify type mismatch blocked");
        eq(Flasher.classifyImg(bootV4,bootV4,"boot",3000,2000).kind,
           "mismatch","classify too big blocked");
        eq(Flasher.classifyImg("PK\u0003\u0004xxxx".getBytes(),null,
           "boot",100,2000).kind,"mismatch","classify zip blocked");
        byte[] vb = new byte[64];
        System.arraycopy("AVB0".getBytes(),0,vb,0,4); vb[7]=1;
        eq(Flasher.parseImgHeader(vb).kind,"vbmeta","hdr vbmeta");
        eq(Flasher.classifyImg(vb,vb,"vbmeta_system",100,2000).kind,
           "cannot","classify vbmeta_system cannot");
        isTrue(Flasher.containsCodename("x warm_global y".getBytes()),
           "codename scan");
        isTrue(!Flasher.containsCodename("warmth".getBytes()),
           "codename no false positive");
        eq(Flasher.parseHexDump("41 4e 44").length,3,"hex dump parse");
        eq(Flasher.classifyZip("pre-device=warm\n",null,null).kind,"warm","zip metadata warm");
        eq(Flasher.classifyZip("pre-device=beryllium\n",null,null).kind,"other","zip metadata other");
        eq(Flasher.classifyZip(null,"assert(getprop(\"ro.product.device\") == \"warm\");",null).kind,"warm","zip updater warm");
        eq(Flasher.classifyZip(null,"assert(getprop(\"ro.product.device\") == \"panther\");",null).kind,"other","zip updater other");
        eq(Flasher.classifyZip(null,null,null).kind,"unknown","zip unknown");


        // ---- v0.3.7 slot selection A / B / Both
        isTrue(dev.isSlotted("recovery"),"recovery slotted");
        isTrue(!dev.isSlotted("super"),"super not slotted");
        eq(Flasher.resolveTargets(dev,"recovery",Flasher.SLOT_CURRENT).get(0).display(),"recovery_b","slot current=_b");
        eq(Flasher.resolveTargets(dev,"recovery",Flasher.SLOT_A).get(0).display(),"recovery_a","slot A");
        eq(Flasher.resolveTargets(dev,"recovery",Flasher.SLOT_B).get(0).display(),"recovery_b","slot B");
        isTrue(Flasher.resolveTargets(dev,"recovery",Flasher.SLOT_BOTH).size()==2,"slot both count");
        eq(Flasher.targetNames(Flasher.resolveTargets(dev,"recovery",Flasher.SLOT_BOTH)),"recovery_a + recovery_b","slot both names A first");
        eq(Flasher.resolveTargets(dev,"recovery",Flasher.SLOT_A).get(0).sizeBytes,100L,"slot A own size");
        isTrue(Flasher.resolveTargets(dev,"super",Flasher.SLOT_BOTH).size()==1,"unslotted both=single");
        eq(Flasher.resolveTargets(dev,"super",Flasher.SLOT_A).get(0).display(),"super","unslotted A=single");
        isTrue(Flasher.resolveTargets(dev,"boot",Flasher.SLOT_A).isEmpty(),"missing slot A empty");
        eq(Flasher.resolveTargets(dev,"boot",Flasher.SLOT_BOTH).size(),1,"both with one present");
        eq(Flasher.slotFromBackupName("recovery_a_20261214-151500.img"),"_a","backup slot a");
        eq(Flasher.slotFromBackupName("init_boot_b_20261214-151500.img"),"_b","backup slot b");
        eq(Flasher.slotFromBackupName("modem_20261214-151500.img"),"","backup slot none");
        eq(Flasher.slotFromBackupName("random.img"),null,"backup slot invalid");

        // ---- StorageVolumes
        eq(StorageVolumes.classify(true,false,false,"Internal","/storage/emulated/0"),StorageVolumes.INTERNAL,"vol internal");
        eq(StorageVolumes.classify(false,true,false,null,"/storage/emulated/0"),StorageVolumes.INTERNAL,"vol emulated");
        eq(StorageVolumes.classify(false,false,true,"SD card","/storage/1234-ABCD"),StorageVolumes.SD_CARD,"vol sd");
        eq(StorageVolumes.classify(false,false,true,"USB drive","/storage/usb"),StorageVolumes.USB,"vol usb desc");
        eq(StorageVolumes.classify(false,false,true,null,"/storage/usbotg"),StorageVolumes.USB,"vol usb path");
        eq(StorageVolumes.classify(false,false,false,"Other","/mnt/x"),StorageVolumes.OTHER,"vol other");
        eq(StorageVolumes.smoothPercent(-1f,50),50f,"vol smooth init");
        isTrue(StorageVolumes.smoothPercent(50f,100)>50f && StorageVolumes.smoothPercent(50f,100)<100f,"vol smooth step");
        eq(StorageVolumes.signature(new String[]{"a:mounted","b:unmounted"}),"a:mounted|b:unmounted|","vol signature");
        // ---- v0.3.8 announcements parse / unread
        java.util.List<Announcements.Item> ann = Announcements.parse(
            "{\"announcements\":[{\"id\":\"a1\",\"date\":\"2026-12-10\","
            + "\"title\":\"Old\",\"body\":\"hi\",\"url\":\"https://t.me/x\"},"
            + "{\"id\":\"a2\",\"date\":\"2026-12-14\",\"title\":\"New \\u09ac\\u09be\\u0982\\u09b2\\u09be\","
            + "\"body\":\"line1\\nline2 \\\"quoted\\\" } brace\",\"url\":\"\"}]}");
        eq(ann.size(),2,"ann parse count");
        eq(ann.get(0).id,"a2","ann newest first");
        eq(ann.get(0).body,"line1\nline2 \"quoted\" } brace","ann unescape");
        isTrue(ann.get(0).title.startsWith("New "),"ann unicode title");
        eq(ann.get(1).url,"https://t.me/x","ann url");
        eq(Announcements.parse(null).size(),0,"ann null");
        eq(Announcements.parse("not json").size(),0,"ann junk");
        eq(Announcements.parse("{\"announcements\":[]}").size(),0,"ann empty");
        eq(Announcements.parse("{\"announcements\":[{\"title\":\"no id\"}]}").size(),0,"ann no id skipped");
        java.util.Set<String> read = Announcements.parseReadIds("a1, update-21");
        eq(Announcements.unreadCount(ann,read),1,"ann unread");
        eq(Announcements.serializeReadIds(read),"a1,update-21","ann read roundtrip");
        eq(Announcements.parseReadIds("").size(),0,"ann read empty");
        isTrue(Announcements.fetchDue(0, Announcements.FETCH_INTERVAL_MS),"ann fetch due");
        isTrue(!Announcements.fetchDue(1000, 2000),"ann fetch throttled");
        eq(Announcements.updateEntryId(21),"update-21","ann update id");

        System.out.println("TESTS: "+pass+" pass, "+fail+" fail");
        if(fail>0) System.exit(1);
    }
}
