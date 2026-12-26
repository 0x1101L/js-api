package org.jsapi.tester;

import java.util.List;

/**
 * Builds the field plan's section 2.3 step 7 "pre-start safety condition" checklist
 * from A-grade results only. This is a status-only transcription of what was read; it
 * does not judge or decide whether anything is safe to start.
 */
final class RemoteStartASafetyChecklist {
    private RemoteStartASafetyChecklist() { }

    static String build(List<RemoteStartATierResult> aResults) {
        StringBuilder out = new StringBuilder();
        out.append("시동 전 안전조건 체크표 (A등급 읽기만, status-only)\n");
        line(out, aResults, RemoteStartATierService.BCM, 17, "IGN 상태(BCM getIGNStatus)");
        out.append("• 기어 상태(BCM getGearStatusInfo) : void 반환이라 A등급 단독으로 값 확인 불가 "
                + "— 리스너/후속 조회가 필요(이 라운드의 B등급 테스트 범위 밖)\n");
        line(out, aResults, RemoteStartATierService.TMU, 23, "차속(TMU getCarSpeed)");
        line(out, aResults, RemoteStartATierService.TMU, 21, "엔진 회전수(TMU getEngSpeed)");
        line(out, aResults, RemoteStartATierService.TMU, 22, "원격시동 상태(TMU getRemoteEngineStatus)");
        line(out, aResults, RemoteStartATierService.TMU, 18, "연료탱크 비율(TMU getFuelTankRatio)");
        line(out, aResults, RemoteStartATierService.TMU, 19, "요소수 정보(TMU getUrealTankInfo)");
        line(out, aResults, RemoteStartATierService.POWER, 1, "전원 상태(Power getPowerStatus)");
        out.append("• isSupportMMCAN : 공개 A 트랜잭션 없음 — 확인 불가로 기록(추정 금지, D 호출 금지)\n");
        return out.toString();
    }

    private static void line(StringBuilder out, List<RemoteStartATierResult> results,
            RemoteStartATierService service, int txn, String label) {
        RemoteStartATierResult match = find(results, service, txn);
        out.append("• ").append(label).append(" : ");
        if (match == null) {
            out.append("확인 안 됨(아직 조회하지 않음)\n");
            return;
        }
        out.append(match.classification.name());
        if (match.rawValue != null) out.append(" · ").append(match.rawValue);
        if (match.exceptionClass != null) out.append(" · ").append(match.exceptionClass);
        out.append('\n');
    }

    private static RemoteStartATierResult find(List<RemoteStartATierResult> results,
            RemoteStartATierService service, int txn) {
        for (int i = 0; i < results.size(); i++) {
            RemoteStartATierResult result = results.get(i);
            if (service.binderName.equals(result.service) && result.txn == txn) return result;
        }
        return null;
    }
}
