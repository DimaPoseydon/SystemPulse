package io.systempulse;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.util.Text;
import java.util.*;
import org.junit.jupiter.api.Test;

class LanguageTest {
  @Test
  void englishWinsOnRussianWindows() {
    var original = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("ru-RU"));
      Text.language("en");
      assertEquals("Overview", Text.t("dashboard"));
      assertEquals("Settings", Text.t("settings"));
      assertEquals("Stable in this test", Text.t("verdictOK"));
      assertEquals("Close window", Text.t("closeApp"));
      Text.language("ru");
      assertEquals("Настройки", Text.t("settings"));
    } finally {
      Locale.setDefault(original);
      Text.language("ru");
    }
  }

  @Test
  void bothLocalesHaveTheSameKeys() throws Exception {
    Properties en = new Properties(), ru = new Properties();
    try (var english = getClass().getResourceAsStream("/i18n/messages.properties");
        var russian = getClass().getResourceAsStream("/i18n/messages_ru.properties")) {
      en.load(english);
      ru.load(russian);
    }
    assertEquals(en.keySet(), ru.keySet());
  }
}
