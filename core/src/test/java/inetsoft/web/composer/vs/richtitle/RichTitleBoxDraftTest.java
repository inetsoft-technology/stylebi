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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleBoxDraftTest {
   @Test
   void aBoxRuleRoundTripsThroughTheDraft() {
      RichTitle t = title("r5", "r2", null);

      assertEquals(t, RichTitleDrafts.toRichTitle(RichTitleDrafts.fromRichTitle(t)));
   }

   @Test
   void anOwnDriverRoundTripsThroughTheDraft() {
      RichTitle t = title("r5", null, "=Text1.value");
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(t);

      assertEquals("=Text1.value", draft.getCells().get(0).getBox().getDriver());
      assertEquals(t, RichTitleDrafts.toRichTitle(draft));
   }

   @Test
   void aNewRuledBoxGetsAnId() {
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title("r5", "r2", null));
      RichTitleDraft.Box box = draft.getCells().get(0).getBox();
      box.setId(null);
      RichTitle back = RichTitleDrafts.toRichTitle(draft);
      String id = back.getCells().get(0).getBox().getId();

      assertNotNull(id);
      assertTrue(id.matches("r\\d+"), id);

      for(TitleRun run : back.getRuns()) {
         assertNotEquals(run.getId(), id);
      }
   }

   @Test
   void aBoxKeepsItsIdThroughTheDraft() {
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title("r5", "r2", null));

      assertEquals("r5", draft.getCells().get(0).getBox().getId());
      assertEquals("r2", draft.getCells().get(0).getBox().getFollow());
      assertEquals(1, draft.getCells().get(0).getBox().getHighlights().size());
   }

   @Test
   void aRuleWithoutAConditionSavesAsTodaysBox() {
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title("r5", "r2", null));
      RichTitleDraft.Box box = draft.getCells().get(0).getBox();
      box.getHighlights().get(0).setConditions(new Object[0]);
      RichTitle back = RichTitleDrafts.toRichTitle(draft);
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      back.writeXML(writer);
      writer.flush();
      String xml = buf.toString();

      assertTrue(xml.contains("<box bg=\"#fde8e8\"/>"), xml);
      assertFalse(xml.contains("follow="), xml);
   }

   @Test
   void boxPreviewsCarryTheMatchAndDriver() {
      RichTitle t = title("r5", "r1", null);
      RichTitleMatch.match(t, new VariableTable(), null);
      List<RichTitleBoxPreview> previews = RichTitleDialogService.boxPreviews(t);

      assertEquals(1, previews.size());
      assertEquals(0, previews.get(0).getRow());
      assertEquals(0, previews.get(0).getCol());
      assertEquals("Warning", previews.get(0).getMatch());
      assertEquals("double", previews.get(0).getDriverType());
      assertEquals("99.3", previews.get(0).getDriverText());
   }

   @Test
   void aBoxWithoutRulesFollowingAStringRunIsPreviewed() {
      RichTitle t = title("r5", "r1", null);
      t.getCells().get(0).getBox().setHighlightGroup(null);
      ((BadgeRun) t.getCells().get(0).getRuns().get(0)).setDriver("Online");
      List<RichTitleBoxPreview> previews = RichTitleDialogService.boxPreviews(t);

      assertEquals(1, previews.size());
      assertEquals("string", previews.get(0).getDriverType());
      assertEquals("Online", previews.get(0).getDriverText());
      assertNull(previews.get(0).getMatch());
   }

   @Test
   void aRunPreviewCarriesTheShownTextOfAnExpressionValue() {
      RichTitle t = title("r5", "r1", null);
      TextRun text = new TextRun("r2", "");
      text.getValue().setDValue("=1 + 1");
      text.getValue().setRValue(Double.valueOf(2));
      t.getCells().get(0).getRuns().add(text);
      List<RichTitleRunPreview> runs = RichTitleDialogService.runPreviews(t, null, null);

      assertEquals("Uptime", runs.get(0).getText());
      assertEquals("2", runs.get(1).getText());
   }

   @Test
   void aBoxRuleWordNeedsNoTranslator() {
      assertEquals("Custom", RichTitleLocalization.boxRuleWord(new CellBox(), "Custom", null));
   }

   private static RichTitle title(String id, String follow, String driver) {
      BadgeRun badge = new BadgeRun("r1", "Uptime");
      badge.setDriver("99.3");
      CellBox box = new CellBox();
      box.setBackground(RunColor.parse("#fde8e8"));
      box.setId(id);
      box.setFollow(follow);
      box.setDriver(driver);
      RunHighlightGroup group = new RunHighlightGroup();
      RunHighlight warning = rule("Warning", XSchema.DOUBLE, XCondition.LESS_THAN, 99.5);
      group.addHighlight("Warning", warning);
      box.setHighlightGroup(group);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(badge);
      cell.setBox(box);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
      return title;
   }
}
