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
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverTranslationTest {
   @Test
   void contentTranslates() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      title.getCells().add(cell);
      TextRun text = new TextRun("a", "Revenue");
      BadgeRun badge = new BadgeRun("g", "12.4%");
      badge.setShowStateWord(true);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      badge.getHighlightGroup().addHighlight("Behind plan", named("Behind plan"));
      badge.setMatchName("Behind plan");
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("This month.");
      cell.getRuns().add(text);
      cell.getRuns().add(badge);
      cell.getRuns().add(info);
      RunTranslator tr = Map.of("Run.a", "Umsatz", "Rule.g.Behind plan", "Hinten",
                                "Info.i", "Diesen Monat.")::get;

      Map<String, RunContent> content = RichTitleResolver.content(
         title, new VSCompositeFormat(), false, SeriesColors.NONE, false, tr);
      assertEquals("Umsatz", content.get("a").getText());
      assertEquals("12.4% Hinten", content.get("g").getText());
      assertEquals("Diesen Monat.", content.get("i").getTooltip());
      assertEquals("Umsatz 12.4% Hinten", content.get("i").getLabel());
   }

   @Test
   void aTranslatedValueRunHasNoCompactText() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      title.getCells().add(cell);
      TextRun value = new TextRun("v", "4823117");
      value.setFormat(new inetsoft.uql.XFormatInfo(inetsoft.uql.XConstants.DECIMAL_FORMAT, "#,##0"));
      value.setValueRun(true);
      cell.getRuns().add(value);
      VSCompositeFormat fmt = new VSCompositeFormat();

      RunContent plain = RichTitleResolver.content(
         title, fmt, false, SeriesColors.NONE, false).get("v");
      assertNotNull(plain.getCompactText());

      RunContent translated = RichTitleResolver.content(
         title, fmt, false, SeriesColors.NONE, false, Map.of("Run.v", "4,8 Mio.")::get).get("v");
      assertEquals("4,8 Mio.", translated.getText());
      assertNull(translated.getCompactText());
   }

   @Test
   void contentWithoutATranslatorIsUnchanged() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle title = RichTitleFixtures.pattern(name);
         VSCompositeFormat fmt = new VSCompositeFormat();
         Map<String, RunContent> plain = RichTitleResolver.content(
            title, fmt, false, SeriesColors.NONE, false);
         assertEquals(plain, RichTitleResolver.content(
            title, fmt, false, SeriesColors.NONE, false, RunTranslator.NONE), name);
         assertEquals(plain, RichTitleResolver.content(
            title, fmt, false, SeriesColors.NONE, false, null), name);
      }
   }

   private static RunHighlight named(String name) {
      RunHighlight rule = new RunHighlight();
      rule.setName(name);
      return rule;
   }
}
