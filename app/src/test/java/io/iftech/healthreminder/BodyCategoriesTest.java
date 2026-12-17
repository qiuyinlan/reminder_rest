package io.iftech.healthreminder;

import static org.junit.Assert.*;
import android.app.Application;
import android.content.Context;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.Calendar;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class BodyCategoriesTest {
    private Application app;
    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("body_categories", Context.MODE_PRIVATE).edit().clear().commit();
        DailyBodyNote.clear(app);
    }
    @Test public void metadataAndAnswersReloadWithoutChangingLegacyNotes() {
        Calendar day = Calendar.getInstance();
        DailyBodyNote.save(app, day, "旧身体记录");
        BodyCategories.Category a = BodyCategories.add(app, "胃口", "🌿", "今天吃得怎么样？");
        BodyCategories.Category b = BodyCategories.add(app, "精神", "", "今天精神如何？");
        BodyCategories.save(app, a.id, day, "不错");
        BodyCategories.save(app, b.id, day, "有点困");
        BodyCategories.Category loaded = BodyCategories.find(app, a.id);
        assertEquals("胃口", loaded.name); assertEquals("🌿", loaded.icon);
        assertEquals("今天吃得怎么样？", loaded.prompt);
        assertEquals("不错", BodyCategories.read(app, a.id, day));
        assertEquals("有点困", BodyCategories.read(app, b.id, day));
        BodyCategories.save(app, a.id, day, "后来好多了");
        assertEquals(1, BodyCategories.answers(app, a.id).size());
        BodyCategories.save(app, a.id, day, "  ");
        assertTrue(BodyCategories.answers(app, a.id).isEmpty());
        assertEquals("旧身体记录", DailyBodyNote.read(app, day));
        assertEquals("精", b.glyph());
    }
    @Test public void daysAreIndependent() {
        Calendar day = Calendar.getInstance();
        BodyCategories.Category c = BodyCategories.add(app, "胃口", "", "吃得好吗？");
        BodyCategories.save(app, c.id, day, "今天"); day.add(Calendar.DAY_OF_MONTH, -1);
        assertEquals("", BodyCategories.read(app, c.id, day));
        BodyCategories.save(app, c.id, day, "昨天");
        assertEquals(2, BodyCategories.answers(app, c.id).size());
    }
    @Test public void fullBackupRestoresCategoryMetadataAndAnswers() throws Exception {
        Calendar day = Calendar.getInstance();
        BodyCategories.Category category = BodyCategories.add(app, "胃口", "🌿", "吃得好吗？");
        BodyCategories.save(app, category.id, day, "很好");
        String backup = AppBackup.exportJson(app);
        app.getSharedPreferences("body_categories", Context.MODE_PRIVATE).edit().clear().commit();
        assertTrue(BodyCategories.all(app).isEmpty());
        AppBackup.restore(app, backup);
        assertEquals("吃得好吗？", BodyCategories.find(app, category.id).prompt);
        assertEquals("很好", BodyCategories.read(app, category.id, day));
    }
    @Test public void rejectsBlankDuplicateAndReservedNames() {
        assertThrows(IllegalArgumentException.class, () -> BodyCategories.add(app, " ", "", "问题"));
        assertThrows(IllegalArgumentException.class, () -> BodyCategories.add(app, "胃口", "", " "));
        assertThrows(IllegalArgumentException.class, () -> BodyCategories.add(app, "睡眠", "", "问题"));
        BodyCategories.add(app, "胃口", "", "问题");
        assertThrows(IllegalArgumentException.class, () -> BodyCategories.add(app, " 胃口 ", "", "另一个问题"));
    }
}
