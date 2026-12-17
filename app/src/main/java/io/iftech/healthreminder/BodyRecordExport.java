package io.iftech.healthreminder;

import android.content.Context;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 身体记录可读 CSV，不作为覆盖恢复用的完整备份。分类按稳定 id 筛选。 */
final class BodyRecordExport {
    static final class Record {
        final String categoryId, date, endDate, type, detail;
        Record(String id, String date, String endDate, String type, String detail) {
            this.categoryId = id; this.date = date; this.endDate = endDate;
            this.type = type; this.detail = detail;
        }
    }
    static Map<String, String> categories(Context c) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("note", "身体记录"); result.put("water", "喝水"); result.put("sweet", "甜食");
        result.put("sleep", "睡眠"); result.put("period", "经期");
        for (BodyCategories.Category category : BodyCategories.all(c)) result.put(category.id, category.name);
        return result;
    }
    static List<Record> collect(Context c) {
        List<Record> result = new ArrayList<>();
        for (Map.Entry<String, String> note : DailyBodyNote.all(c))
            result.add(new Record("note", note.getKey(), note.getKey(), "身体记录", note.getValue()));
        for (BodyCategories.Category category : BodyCategories.all(c))
            for (Map.Entry<String, String> answer : BodyCategories.answers(c, category.id).entrySet())
                result.add(new Record(category.id, answer.getKey(), answer.getKey(), category.name, answer.getValue()));
        for (String date : dates(c, "water_log")) {
            Calendar day = day(date);
            for (WaterLog.Entry e : WaterLog.entries(c, day))
                result.add(new Record("water", date, date, "喝水", time(e.at) + " " + e.ml + "ml"));
        }
        for (String date : dates(c, "sweet_log")) {
            for (SweetLog.Entry e : SweetLog.entries(c, day(date)))
                result.add(new Record("sweet", date, date, "甜食", time(e.at) + " " + e.text));
        }
        for (String date : dates(c, "sleep_log")) {
            Calendar day = day(date);
            int score = SleepLog.score(c, day); String note = SleepLog.note(c, day);
            if (score > 0 || !note.isEmpty())
                result.add(new Record("sleep", date, date, "睡眠", (score > 0 ? score + "分 " : "") + note));
        }
        for (PeriodLog.Range range : PeriodLog.all(c)) {
            result.add(new Record("period", range.startKey, range.effectiveEndKey(), "经期",
                    "开始 " + range.startKey + (range.ongoing() ? "，进行中" : "，结束 " + range.endKey)));
        }
        result.sort(Comparator.comparing((Record r) -> r.date).thenComparing(r -> r.categoryId));
        return result;
    }
    private static Set<String> dates(Context c, String prefs) {
        Set<String> dates = new TreeSet<>();
        for (String key : c.getSharedPreferences(prefs, Context.MODE_PRIVATE).getAll().keySet()) {
            String date = key.length() == 11 && (key.startsWith("d") || key.startsWith("n")) ? key.substring(1) : key;
            try { if (date.matches("\\d{4}-\\d{2}-\\d{2}")) { LocalDate.parse(date); dates.add(date); } }
            catch (java.time.DateTimeException ignored) { }
        }
        return dates;
    }
    private static Calendar day(String key) {
        LocalDate date = LocalDate.parse(key); Calendar day = Calendar.getInstance();
        day.clear(); day.set(date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth()); return day;
    }
    private static String time(long at) {
        return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(new java.util.Date(at));
    }
    static List<String> months(List<Record> records) {
        Set<String> months = new TreeSet<>(Collections.reverseOrder());
        for (Record record : records) {
            YearMonth end = YearMonth.from(LocalDate.parse(record.endDate));
            for (YearMonth month = YearMonth.from(LocalDate.parse(record.date)); !month.isAfter(end); month = month.plusMonths(1))
                months.add(month.toString());
        }
        return new ArrayList<>(months);
    }
    /** null 表示全部，空集合表示没有选择；跨月经期按区间相交匹配，整条只导出一次。 */
    static List<Record> filter(List<Record> records, Set<String> categories, Set<String> months) {
        List<Record> result = new ArrayList<>();
        for (Record record : records) {
            if (categories != null && !categories.contains(record.categoryId)) continue;
            boolean match = months == null;
            if (months != null) for (String month : months) {
                YearMonth m = YearMonth.parse(month);
                if (record.date.compareTo(m.atEndOfMonth().toString()) <= 0
                        && record.endDate.compareTo(m.atDay(1).toString()) >= 0) { match = true; break; }
            }
            if (match) result.add(record);
        }
        return result;
    }
    static String csv(List<Record> records) {
        List<BodyDataExporter.Entry> entries = new ArrayList<>();
        for (Record record : records) entries.add(new BodyDataExporter.Entry(record.date, record.type, record.detail));
        return BodyDataExporter.csv(new BodyDataExporter.Snapshot(entries, 0, 0));
    }
    private BodyRecordExport() { }
}
