package io.iftech.healthreminder;

import static org.junit.Assert.*;
import android.app.Application;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class BodyRecordExportTest {
    @Test public void multiSelectIntersectionAndAllAndEmptyAreDifferent() {
        List<BodyRecordExport.Record> records = Arrays.asList(
                record("a", "2026-11-02", "甲"), record("a", "2026-12-02", "乙"),
                record("b", "2026-12-03", "丙"), record("c", "2026-12-04", "丁"),
                record("b", "2027-01-01", "戊"));
        assertEquals(5, BodyRecordExport.filter(records, null, null).size());
        assertTrue(BodyRecordExport.filter(records, Collections.emptySet(), null).isEmpty());
        assertTrue(BodyRecordExport.filter(records, null, Collections.emptySet()).isEmpty());
        assertEquals(3, BodyRecordExport.filter(records, new HashSet<>(Arrays.asList("a", "b")),
                new HashSet<>(Arrays.asList("2026-11", "2026-12"))).size());
        assertEquals(Arrays.asList("2027-01", "2026-12", "2026-11"), BodyRecordExport.months(records));
    }
    @Test public void crossMonthPeriodIsIncludedOnlyOnce() {
        List<BodyRecordExport.Record> records = Collections.singletonList(new BodyRecordExport.Record(
                "period", "2026-11-29", "2026-12-04", "经期", "跨月"));
        assertEquals(Arrays.asList("2026-12", "2026-11"), BodyRecordExport.months(records));
        assertEquals(1, BodyRecordExport.filter(records, null, Collections.singleton("2026-12")).size());
        assertEquals(1, BodyRecordExport.filter(records, null, new HashSet<>(Arrays.asList("2026-11", "2026-12"))).size());
        assertTrue(BodyRecordExport.filter(records, null, Collections.singleton("2027-01")).isEmpty());
    }
    @Test public void csvEscapesQuotesCommaAndNewline() {
        String csv = BodyRecordExport.csv(Collections.singletonList(record("a", "2026-12-02", "逗号,引号\"\n换行")));
        assertEquals("日期,类型,详情\r\n2026-12-02,分类,\"逗号,引号\"\"\n换行\"\r\n", csv);
    }
    @Test public void collectsLegacyAndCustomAndHiddenBuiltins() {
        Application app = RuntimeEnvironment.getApplication();
        for (String prefs : new String[]{"body_categories", "daily_body_notes", "water_log", "sweet_log", "sleep_log"})
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit();
        Calendar day = Calendar.getInstance(); day.set(2026, Calendar.DECEMBER, 2);
        DailyBodyNote.save(app, day, "旧记录");
        BodyCategories.Category custom = BodyCategories.add(app, "胃口", "", "吃得好吗？");
        BodyCategories.save(app, custom.id, day, "挺好");
        WaterLog.add(app, day, 200); WaterLog.setEnabled(app, false);
        SweetLog.add(app, day, "蛋糕"); SleepLog.setScore(app, day, 4); SleepLog.setNote(app, day, "睡得好");
        List<BodyRecordExport.Record> all = BodyRecordExport.collect(app);
        for (String id : Arrays.asList("note", custom.id, "water", "sweet", "sleep")) {
            assertEquals(id, 1, BodyRecordExport.filter(all, Collections.singleton(id), Collections.singleton("2026-12")).size());
        }
    }
    private BodyRecordExport.Record record(String category, String date, String detail) {
        return new BodyRecordExport.Record(category, date, date, "分类", detail);
    }
}
