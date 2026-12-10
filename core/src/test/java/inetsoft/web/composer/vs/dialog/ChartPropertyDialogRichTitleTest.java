/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.web.composer.vs.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.web.composer.model.vs.TitlePropPaneModel;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartPropertyDialogRichTitleTest {
   private ChartVSAssemblyInfo chart(boolean marked) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();

      if(marked) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      info.initDefaultFormat();
      return info;
   }

   private String flat(ChartVSAssemblyInfo info) {
      return info.getTitle();
   }

   @Test
   void aMarkedRichChartSendsItsDraftAndFlatText() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertEquals(Boolean.TRUE, m.getRichTitleMarked());
      assertNotNull(m.getRichTitle());
      assertEquals(flat(info), m.getFlatTitle());
      assertEquals("Chart", m.getTitle());
   }

   @Test
   void anUnmarkedRichChartSendsOnlyItsFlatTextAsTheTitle() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertEquals(Boolean.FALSE, m.getRichTitleMarked());
      assertNull(m.getRichTitle());
      assertEquals(flat(info), m.getFlatTitle());
      assertEquals(flat(info), m.getTitle());
   }

   @Test
   void aPlainChartSendsNoRichFields() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertNull(m.getRichTitle());
      assertNull(m.getFlatTitle());
      JsonNode json = new ObjectMapper().valueToTree(m);
      assertFalse(json.has("richTitle"));
      assertFalse(json.has("flatTitle"));
   }

   @Test
   void theDraftIsStoredAndTheOldPlainTitleIgnored() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      RichTitle rt = RichTitleFixtures.pattern("B");
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(rt);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle("stale");
      m.setRichTitle(draft);
      String before = info.getTitleValue();

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals(before, info.getTitleValue());
      assertEquals(RichTitleDrafts.toRichTitle(draft), info.getRichTitle());
   }

   @Test
   void plainHandedBackIsStoredAndTheRichTitleRemoved() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle("Plain now");

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals("Plain now", info.getTitleValue());
      assertNull(info.getRichTitle());
   }

   @Test
   void anUnchangedFieldOnAnUnmarkedChartWritesNothing() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(info, m);
      RichTitle before = info.getRichTitle();

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertNotNull(info.getRichTitle());
      assertEquals(before, info.getRichTitle());
      assertEquals("Chart", info.getTitleValue());
   }

   @Test
   void aChangedFieldOnAnUnmarkedChartReplacesTheRichTitle() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(info, m);
      m.setTitle("Typed over");

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertNull(info.getRichTitle());
      assertEquals("Typed over", info.getTitleValue());
   }

   @Test
   void applyingTwiceChangesNothing() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("C")));

      ChartPropertyDialogService.applyRichTitle(info, m);
      RichTitle first = info.getRichTitle();
      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals(first, info.getRichTitle());
      assertEquals(first.getRuns().stream().map(r -> r.getId()).toList(),
                   info.getRichTitle().getRuns().stream().map(r -> r.getId()).toList());
   }
}
