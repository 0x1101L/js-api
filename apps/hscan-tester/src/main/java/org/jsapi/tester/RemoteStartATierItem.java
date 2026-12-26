package org.jsapi.tester;

/**
 * One fixed A/B whitelist entry: a service, its transaction code, the method name it
 * documents, and the return shape to read from the reply {@code Parcel}. Source: the
 * step-2 field plan's A/B tables. Instances are only ever built by
 * {@link RemoteStartATierWhitelist} from hardcoded source constants; nothing in this
 * app builds one from a loop over a numeric range.
 */
final class RemoteStartATierItem {
    enum ReturnKind { VOID, BOOLEAN, INT, BYTE, FLOAT }
    enum Grade { A, B }

    final RemoteStartATierService service;
    final int txn;
    final String methodName;
    final ReturnKind returnKind;
    final Grade grade;

    RemoteStartATierItem(RemoteStartATierService service, int txn, String methodName,
            ReturnKind returnKind, Grade grade) {
        this.service = service;
        this.txn = txn;
        this.methodName = methodName;
        this.returnKind = returnKind;
        this.grade = grade;
    }
}
