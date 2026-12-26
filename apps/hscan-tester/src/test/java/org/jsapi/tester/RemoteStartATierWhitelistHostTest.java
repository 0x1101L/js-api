package org.jsapi.tester;

import java.util.ArrayList;
import java.util.List;

/**
 * Host-JVM safety check for the remote-start A/B whitelist: asserts the fixed
 * transaction-code lists never overlap the plan's D-grade (danger) numbers, and that
 * each service's A-grade count matches the source report's table, before any of this
 * ever reaches a vehicle.
 */
public final class RemoteStartATierWhitelistHostTest {
    public static void main(String[] args) {
        int checks = 0;

        List<RemoteStartATierItem> aGrade = RemoteStartATierWhitelist.aGradeReads();
        List<RemoteStartATierItem> bGrade = RemoteStartATierWhitelist.bGradeListeners();
        checks += expect(aGrade.size(), 70, "A-grade whitelist size");
        checks += expect(bGrade.size(), 6, "B-grade whitelist size");

        RemoteStartATierService[] services = RemoteStartATierService.values();
        for (int s = 0; s < services.length; s++) {
            RemoteStartATierService service = services[s];
            int[] danger = RemoteStartATierWhitelist.dangerTxnsForSelfCheck(service);
            assertNoOverlap(aGrade, service, danger, "A-grade");
            assertNoOverlap(bGrade, service, danger, "B-grade");
            checks++;
        }

        checks += expect(countFor(aGrade, RemoteStartATierService.BCM), 13, "BCM A-grade count");
        checks += expect(countFor(aGrade, RemoteStartATierService.TMU), 52, "TMU A-grade count");
        checks += expect(countFor(aGrade, RemoteStartATierService.POWER), 5, "Power A-grade count");
        checks += expect(countFor(bGrade, RemoteStartATierService.BCM), 2, "BCM B-grade count");
        checks += expect(countFor(bGrade, RemoteStartATierService.TMU), 2, "TMU B-grade count");
        checks += expect(countFor(bGrade, RemoteStartATierService.POWER), 2, "Power B-grade count");

        RemoteStartATierResult ok = RemoteStartATierResult.ok("com.hkmc.micom.bcm", "getIGNStatus", 17, Boolean.TRUE);
        if (ok.classification != RemoteStartATierResult.Classification.OK
                || !ok.toLine().contains("getIGNStatus") || !ok.toLine().contains("txn=17")) {
            throw new AssertionError("result toLine formatting");
        }
        checks++;

        List<RemoteStartATierResult> results = new ArrayList<RemoteStartATierResult>();
        results.add(ok);
        String checklist = RemoteStartASafetyChecklist.build(results);
        if (!checklist.contains("IGN") || !checklist.contains("isSupportMMCAN")) {
            throw new AssertionError("safety checklist missing expected lines");
        }
        checks++;

        System.out.println("RemoteStartATierWhitelistHostTest: " + checks + " checks passed");
    }

    private static void assertNoOverlap(List<RemoteStartATierItem> items, RemoteStartATierService service,
            int[] danger, String label) {
        for (int i = 0; i < items.size(); i++) {
            RemoteStartATierItem item = items.get(i);
            if (item.service != service) continue;
            for (int d = 0; d < danger.length; d++) {
                if (danger[d] == item.txn) {
                    throw new AssertionError(label + " list includes a D-grade txn: " + service + " " + item.txn);
                }
            }
        }
    }

    private static int countFor(List<RemoteStartATierItem> items, RemoteStartATierService service) {
        int count = 0;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).service == service) count++;
        }
        return count;
    }

    private static int expect(int actual, int expected, String label) {
        if (actual != expected) throw new AssertionError(label + ": expected " + expected + " got " + actual);
        return 1;
    }
}
