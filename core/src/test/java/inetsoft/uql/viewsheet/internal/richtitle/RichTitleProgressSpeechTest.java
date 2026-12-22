/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.util.Catalog;
import inetsoft.util.ConfigurationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a screen reader says for a progress run.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressSpeechTest {
   @BeforeEach
   void keepTheCatalogAndLocale() {
      getterKey = Catalog.class.getName() + ".catalogGetter";
      previousGetter = ConfigurationContext.getContext().get(getterKey);
      previousFormat = Locale.getDefault(Locale.Category.FORMAT);
   }

   @AfterEach
   void restoreTheCatalogAndLocale() {
      if(previousGetter == null) {
         ConfigurationContext.getContext().remove(getterKey);
      }
      else {
         ConfigurationContext.getContext().put(getterKey, previousGetter);
      }

      Locale.setDefault(Locale.Category.FORMAT, previousFormat);
   }

   @Test
   void theWholePercentOfTarget() {
      String[] values = { "0", "36", "72", "100", "104", "118", "120", "-20" };
      String[] spoken = { "0% of target", "36% of target", "72% of target", "100% of target",
                          "104% of target", "118% of target", "120% of target",
                          "-20% of target" };

      for(int i = 0; i < values.length; i++) {
         assertEquals(spoken[i], say(bar("p", values[i], "100")), "value " + values[i]);
      }
   }

   @Test
   void thePercentIsRoundedHalfUp() {
      assertEquals("0% of target", say(bar("p", "0.4", "100")));
      assertEquals("100% of target", say(bar("p", "99.6", "100")),
                   "said full while the bar is not full");
      assertEquals("73% of target", say(bar("p", "72.6", "100")));
      assertEquals("72% of target", say(bar("p", "72.4", "100")));
      assertEquals("72% of target", say(bar("p", "2304000", "3200000")));
   }

   @Test
   void aLargePercentIsAWholeNumberWithTheLocalesGrouping() {
      Locale.setDefault(Locale.Category.FORMAT, Locale.US);
      assertEquals("1,234,500% of target", say(bar("p", "12345", "1")));

      Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
      assertEquals("1.234.500% of target", say(bar("p", "12345", "1")));
   }

   @Test
   void aPercentPastALongIsStillTheNumber() {
      Locale.setDefault(Locale.Category.FORMAT, Locale.US);
      String text = say(bar("p", "1e20", "1"));

      assertEquals("10,000,000,000,000,000,000,000% of target", text);
      assertFalse(text.contains("E"), text);
   }

   // never a non-finite number, never empty
   @Test
   void everyValueTargetPairSpeaksAWholePercentOrTheMissingText() {
      Locale.setDefault(Locale.Category.FORMAT, Locale.US);
      Object[] values = { null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                          "abc", "", -20, 0, 36, 72, 100, 104, 120, 1e308, 4.9e-324 };
      Object[] targets = { null, Double.NaN, Double.POSITIVE_INFINITY, "abc", "", -5, -0.0, 0,
                           1e-300, 100, 1e308 };
      Pattern whole = Pattern.compile("-?\\d{1,3}(,\\d{3})*% of target");

      for(Object value : values) {
         for(Object target : targets) {
            ProgressRun run = bar("p", "=v", "=t");
            run.getValue().setRValue(value);
            run.getTarget().setRValue(target);
            String text = assertDoesNotThrow(() -> RichTitleSpeech.progressText(run, null));
            String what = value + " / " + target + " -> " + text;

            assertFalse(text.isEmpty(), what);

            if(run.ratio() == null) {
               assertEquals("\u2014", text, what);
            }
            else {
               assertTrue(whole.matcher(text).matches(), what);
            }
         }
      }
   }

   @Test
   void missingDataSaysTheMissingText() {
      assertEquals("\u2014", say(bar("p", "72", "0")), "the default missing text");
      assertEquals("\u2014", say(bar("p", "", "100")));

      ProgressRun custom = bar("p", "72", "-5");
      custom.setNullText("No quota set");
      assertEquals("No quota set", say(custom));
   }

   @Test
   void aTranslatedMissingTextIsReadThroughItsTextId() {
      ProgressRun run = bar("p", "72", "0");
      run.setNullText("No quota set");
      RunTranslator tr = Map.of("NullText.p", "Kein Ziel", "Run.p", "Wrong")::get;

      assertEquals("Kein Ziel", RichTitleSpeech.sentence(title(run), new VSCompositeFormat(), tr));
      assertEquals("Kein Ziel", RichTitleSpeech.progressText(run, tr));
      assertEquals("72% of target", RichTitleSpeech.sentence(
         title(bar("p", "72", "100")), new VSCompositeFormat(), tr), "data is never translated text");
   }

   // an emptied missing text is silent, as on a text run
   @Test
   void anEmptiedMissingTextSaysWhatATextRunSays() {
      TextRun text = new TextRun("t", "=script");
      text.setNullText("");
      ProgressRun bar = bar("p", "72", "0");
      bar.setNullText("");

      assertEquals("", RichTitleText.runText(text, new VSCompositeFormat()));
      assertEquals("", RichTitleSpeech.progressText(bar, null));
      assertNull(RichTitleSpeech.sentence(title(text), new VSCompositeFormat()),
                 "a text run alone says nothing");
      assertNull(RichTitleSpeech.sentence(title(bar), new VSCompositeFormat()),
                 "and so does the bar");
   }

   @Test
   void aHiddenBarIsSilent() {
      ProgressRun hidden = bar("p", "72", "0");
      hidden.setHideWhenEmpty(true);
      ProgressRun shown = bar("p", "72", "0");

      assertEquals("Quota", say(new TextRun("a", "Quota"), hidden));
      assertEquals("Quota \u2014", say(new TextRun("a", "Quota"), shown));
   }

   @Test
   void theBarSpeaksAtItsPlace() {
      TextRun percent = new TextRun("b", "72%");
      percent.setBreakBefore(true);

      assertEquals("Quota attainment 72% 72% of target Target $3.2M",
                   say(new TextRun("a", "Quota attainment"), percent, bar("p", "72", "100"),
                       new TextRun("c", "Target $3.2M")));
   }

   @Test
   void eachCellIsItsOwnPartOfTheSentence() {
      RichTitle title = title(new TextRun("a", "Quota"));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      TitleCell cell = new TitleCell(0, 1);
      cell.getRuns().add(bar("p", "72", "100"));
      title.getCells().add(cell);

      assertEquals("Quota, 72% of target", RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void theAltTextStillWins() {
      RichTitle title = title(new TextRun("a", "Quota"), bar("p", "72", "100"));
      title.setAltTextValue("Quota is on track");

      assertEquals("Quota is on track", RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   // built from the runs, so a bar the fit leaves out is still spoken
   @Test
   void theSentenceDoesNotDependOnTheLayout() {
      ProgressRun fill = bar("p", "72", "100");
      ProgressRun fixed = bar("q", "36", "100");
      fixed.setBarWidth(1000);
      RichTitle title = title(new TextRun("a", "Quota attainment"), fill, fixed);

      assertEquals("Quota attainment 72% of target 36% of target",
                   RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void anotherLocaleTranslatesThePhrase() {
      Catalog french = Catalog.getResCatalog(BUNDLE, Locale.FRENCH);
      Catalog.CatalogGetter before = Catalog.getCatalogGetter();
      Catalog.setCatalogGetter((user, type) -> Catalog.DEFAULT.equals(type) ?
         french : before.getCatalog(user, type));
      Locale.setDefault(Locale.Category.FORMAT, Locale.US);

      String[] values = { "0", "36", "72", "100", "104", "118", "120", "-20", "0.4", "99.6" };
      String[] spoken = { "0", "36", "72", "100", "104", "118", "120", "-20", "0", "100" };

      for(int i = 0; i < values.length; i++) {
         assertEquals(spoken[i] + " % de l'objectif", say(bar("p", values[i], "100")),
                      "value " + values[i]);
      }


      ProgressRun missing = bar("p", "72", "0");
      missing.setNullText("No quota set");
      assertEquals("No quota set", say(missing), "an authored text is said as written");
   }

   @Test
   void theEnglishPhraseIsTheKey() {
      assertEquals("72% of target",
                   Catalog.getCatalog().getString("{0}% of target", Math.round(0.72 * 100)));
   }

   private static String say(TitleRun... runs) {
      return RichTitleSpeech.sentence(title(runs), new VSCompositeFormat());
   }

   private static ProgressRun bar(String id, String value, String target) {
      return new ProgressRun(id, value, target);
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(Arrays.asList(runs));
      title.getCells().add(cell);
      return title;
   }

   private String getterKey;
   private Object previousGetter;
   private Locale previousFormat;

   private static final String BUNDLE =
      "inetsoft/uql/viewsheet/internal/richtitle/RichTitleProgressTestBundle";
}
