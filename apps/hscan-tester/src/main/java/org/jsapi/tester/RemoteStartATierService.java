package org.jsapi.tester;

/**
 * The three MICOM services named in the remote-start field plan. Binder service
 * name and AIDL interface descriptor are copied from the step-2 field plan
 * (veloster_js_remote_start_txn_map_and_step2_plan_2026-12-26.md, part 1).
 */
enum RemoteStartATierService {
    BCM("com.hkmc.micom.bcm", "com.hkmc.bcm.IBCMService"),
    TMU("com.hkmc.micom.tmu", "com.hkmc.tmu.ITMUService"),
    POWER("com.hkmc.micom.power", "com.hkmc.power.IMicomPowerService");

    final String binderName;
    final String descriptor;

    RemoteStartATierService(String binderName, String descriptor) {
        this.binderName = binderName;
        this.descriptor = descriptor;
    }
}
