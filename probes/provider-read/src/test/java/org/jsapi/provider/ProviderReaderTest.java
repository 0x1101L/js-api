package org.jsapi.provider;

import java.util.Map;

public final class ProviderReaderTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static final class Fake implements ProviderReader.Source, ProviderReader.Rows {
        int queries, position, count, valueReads;
        boolean closed, nullCursor, denied, queryError, rowError, closeError, duplicate;
        String[] returnedColumns;
        final SecurityException securityFailure = new SecurityException("query denied");
        final Exception queryFailure = new Exception("query failed");
        final Exception rowFailure = new Exception("row read failed");
        final Exception closeFailure = new Exception("cursor close failed");
        public ProviderReader.Rows query(String uri) throws Exception {
            queries++;
            if (denied) throw securityFailure;
            if (queryError) throw queryFailure;
            return nullCursor ? null : this;
        }
        public String[] columns() { return returnedColumns != null ? returnedColumns : duplicate ? new String[]{"value", "value"} : new String[]{"value", "nullable"}; }
        public boolean next() throws Exception { if (rowError) throw rowFailure; return position++ < count; }
        public String value(int i) { valueReads++; return i == 0 ? "row" : null; }
        public void close() throws Exception { closed = true; if (closeError) throw closeFailure; }
    }
    private static ProviderReader.Result run(Fake fake) { return new ProviderReader(fake).query(ProviderReader.VEHICLE_INFO); }
    public static void main(String[] args) {
        Fake f = new Fake(); ProviderReader reader = new ProviderReader(f);
        check(f.queries == 0, "construction must not query");
        for (String bad : new String[]{null, "", ProviderReader.VEHICLE_INFO + "?x=1", ProviderReader.VEHICLE_INFO + "/1", ProviderReader.VEHICLE_INFO.replace("content://", "CONTENT://"), "content://other/vehicle_info"})
            check(reader.query(bad).status == ProviderReader.Status.INVALID_URI, "reject URI");
        check(f.queries == 0, "invalid URI reached source");
        f.count = 1; ProviderReader.Result result = run(f);
        check(result.status == ProviderReader.Status.OK && result.rows.size() == 1 && f.closed, "one row closes");
        check(result.rows.get(0).containsKey("nullable") && result.rows.get(0).get("nullable") == null, "null preserved");
        try { result.rows.get(0).put("x", "y"); throw new AssertionError("row mutable"); } catch (UnsupportedOperationException expected) { checks++; }
        f = new Fake(); check(run(f).status == ProviderReader.Status.EMPTY && f.closed, "empty closes");
        f = new Fake(); f.nullCursor = true; check(run(f).status == ProviderReader.Status.NULL_CURSOR, "null cursor");
        f = new Fake(); f.denied = true; result = run(f);
        check(result.status == ProviderReader.Status.DENIED && result.cause == f.securityFailure,
                "denied result retains cause");
        f = new Fake(); f.queryError = true; result = run(f);
        check(result.status == ProviderReader.Status.ERROR && result.cause == f.queryFailure,
                "query error retains cause");
        f = new Fake(); f.rowError = true; result = run(f);
        check(result.status == ProviderReader.Status.ERROR && result.cause == f.rowFailure
                && f.closed, "iteration error retains cause and closes");
        f = new Fake(); f.duplicate = true; check(run(f).status == ProviderReader.Status.ERROR && f.closed, "duplicate columns");
        f = new Fake(); f.closeError = true; result = run(f);
        check(result.status == ProviderReader.Status.ERROR && result.cause == f.closeFailure
                && result.closeFailure == f.closeFailure && f.closed, "close error retained");
        f = new Fake(); f.rowError = true; f.closeError = true; result = run(f);
        check(result.status == ProviderReader.Status.ERROR && result.cause == f.rowFailure
                && result.closeFailure == f.closeFailure,
                "query and cleanup failures remain distinguishable");
        f = new Fake(); f.count = 51; result = run(f); check(result.rows.size() == 50 && result.truncated && f.closed, "bounded rows");
        f = new Fake(); f.count = 50; result = run(f); check(result.rows.size() == 50 && !result.truncated, "exact boundary");
        check(ProviderReader.candidateUris().size() == 28, "candidate inventory size");
        String[] projection = ProviderReader.projectionFor(ProviderReader.VALET_STATS);
        check(projection.length == 9 && !java.util.Arrays.asList(projection).contains("valet_password"), "valet projection excludes password");
        projection[0] = "valet_password";
        check("valet_mode".equals(ProviderReader.projectionFor(ProviderReader.VALET_STATS)[0]), "projection is defensive copy");
        check(ProviderReader.projectionFor(ProviderReader.VEHICLE_INFO) == null, "other queries retain projection");
        f = new Fake(); f.returnedColumns = ProviderReader.projectionFor(ProviderReader.VALET_STATS); f.count = 1;
        result = new ProviderReader(f).query(ProviderReader.VALET_STATS);
        check(result.status == ProviderReader.Status.OK && result.rows.size() == 1 && f.closed, "valet allowed projection");
        f = new Fake(); f.returnedColumns = new String[]{"valet_password"}; f.count = 1;
        result = new ProviderReader(f).query(ProviderReader.VALET_STATS);
        check(result.status == ProviderReader.Status.ERROR && f.valueReads == 0 && f.closed, "unexpected columns rejected before values read");
        f = new Fake();
        result = new ProviderReader(f).query(ProviderReader.ADDITIONAL_INFO);
        check(result.status == ProviderReader.Status.EMPTY && f.queries == 1 && f.closed,
                "additional info candidate reaches read source and closes cursor");
        for (String candidate : ProviderReader.candidateUris())
            check(ProviderReader.isAllowed(candidate), "candidate allowed");
        check(!ProviderReader.isAllowed("content://com.hkmc.telematics.common.db.mofgen2LogDB/all"), "non-exported provider excluded");
        check(!ProviderReader.isAllowed("content://com.hkmc.telematics.common.db.telematicsDB/all"), "non-exported provider excluded");
        System.out.println("ProviderReader host fake checks: " + checks + " passed");
    }
}
