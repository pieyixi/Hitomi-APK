package app.hitomi.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@Config(sdk = {34}, application = android.app.Application.class)
@RunWith(RobolectricTestRunner.class)
public class EhTagDatabaseTest {

  @Test
  public void hitomiBridgeTranslatesKnownLanguagesAndSkipsNamespacePrefix() {
    EhTagDatabase db = EhTagDatabase.getInstance(null);
    assertEquals("日语", db.getTranslation("language:japanese"));
    assertEquals("中文", db.getTranslation("language:chinese"));
    assertEquals("英语", db.getTranslation("language:english"));
    assertNull(db.getTranslation("n:female"));
  }
}
