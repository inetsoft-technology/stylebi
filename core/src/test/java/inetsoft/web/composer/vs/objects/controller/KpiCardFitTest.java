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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.VSObjectFormatInfoModel;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.controller.FormatPainterService;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.composer.vs.objects.event.*;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.graph.handler.ChartRegionHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * When a composer edit fits the height of a card. The content height here is a plain sum of the
 * label, the font and the width, so no font of the machine is measured.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = BaseTestConfiguration.class, initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class KpiCardFitTest {
   @BeforeEach
   void setUp() throws Exception {
      vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      card = new CardAssembly(vs, "Card1");
      vs.addAssembly(card);
      KpiCard settings = new KpiCard();
      settings.setLabel("Sales");
      info().setKpiCard(settings);
      info().setRichTitle(KpiCardLayouts.build(settings));
      info().setPixelOffset(new Point(0, 0));
      info().setPixelSize(new Dimension(220, 100));
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));
   }

   @Test
   void aNewCardKeepsItsHeightUntilTheContentHeightChanges() {
      assertNotEquals(100, content(), "premise: the content needs another height");
      TextVSAssemblyInfo before = KpiCardService.beforeEdit(card);
      info().getKpiCard().setTinted(true);

      assertFalse(KpiCardService.afterEdit(card, before));
      assertEquals(100, height());

      info().getKpiCard().setLabel("Sales of the year");
      assertTrue(KpiCardService.afterEdit(card, before));
      assertEquals(content(), height());
      assertEquals(220, info().getPixelSize().width);

      before = KpiCardService.beforeEdit(card);
      info().getKpiCard().setLabel(null);
      assertTrue(KpiCardService.afterEdit(card, before));
      assertEquals(content(), height(), "it also shrinks");
   }

   @Test
   void theLayoutSizeFollows() {
      info().setLayoutSize(new Dimension(300, 100));
      change();

      assertEquals(new Dimension(300, content()), info().getLayoutSize());
      assertEquals(new Dimension(220, content()), info().getPixelSize());
   }

   @Test
   void anAuthorsHeightAndAnUnmarkedCardStay() {
      info().setUserSize(true);
      assertFalse(change());
      assertEquals(100, height());

      info().setUserSize(false);
      info().setVizMark(null);
      assertFalse(change());
      assertEquals(100, height());
   }

   @Test
   void aNormalTextIsNeverFitted() {
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);
      assertNull(KpiCardService.beforeEdit(text));
      assertNull(KpiCardService.beforeEdit(new GaugeVSAssembly(vs, "Gauge1")));
      TextVSAssemblyInfo before = (TextVSAssemblyInfo) text.getVSAssemblyInfo().clone();
      Dimension size = before.getPixelSize();
      text.setTextValue("a much longer text than before");

      assertFalse(KpiCardService.afterEdit(text, before));
      assertFalse(KpiCardService.afterEdit(text, null));
      assertEquals(size, text.getVSAssemblyInfo().getPixelSize());
   }

   @Test
   void aCardAboveBottomTabsKeepsItsLowerEdge() {
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
      vs.addAssembly(tab);
      tabInfo.setAssemblies(new String[] { "Card1" });
      tabInfo.setBottomTabsValue(true);
      tabInfo.setPixelOffset(new Point(0, 400));
      info().setPixelOffset(new Point(0, 300));

      assertTrue(change());

      assertEquals(400, info().getPixelOffset().y + height());
      assertEquals(400, tabInfo.getPixelOffset().y);
   }

   @Test
   void aNewWidthFitsAndANewHeightIsTheAuthors() throws Exception {
      resize(120, 100);
      assertEquals(new Dimension(120, content()), info().getPixelSize());
      assertFalse(info().isUserSize());

      resize(120, height());
      assertFalse(info().isUserSize(), "Align resends the size");
   }

   // waits for lane A: a card's height is the author's once dragged, whatever its density size
   @Test
   void aDraggedHeightStaysThroughLaterEdits() throws Exception {
      resize(220, 140);
      assertTrue(info().isUserSize());
      assertEquals(140, height());

      resize(120, 140);
      assertEquals(new Dimension(120, 140), info().getPixelSize());
      assertFalse(change());
      assertEquals(140, height());
   }

   @Test
   void theFormatPainterFitsOnlyForAnotherFont() throws Exception {
      VSObjectFormatInfoModel old = new VSObjectFormatInfoModel();
      VSObjectFormatInfoModel color = new VSObjectFormatInfoModel();
      color.setColorType("Static");
      color.setColor("#112233");
      RichTitle title = info().getRichTitle().clone();
      KpiCard settings = info().getKpiCard().clone();

      format(old, color);
      assertEquals(100, height());

      VSObjectFormatInfoModel font = new VSObjectFormatInfoModel();
      font.setFont(new FontInfo(new StyleFont("Arial", Font.PLAIN, 30)));
      format(old, font);
      assertEquals(30, info().getFormat().getFont().getSize(), "premise: the font is set");
      assertEquals(content(), height());
      assertEquals(title, info().getRichTitle(), "the format painter copies formats only");
      assertEquals(settings, info().getKpiCard());
   }

   @Test
   void advancedFitsTheHeight() throws Exception {
      RichTitle title = info().getRichTitle().clone();
      ((TextRun) title.getRun(KpiCardNames.LABEL_RUN)).setValue("A label that is longer");
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName("Card1");
      event.setDraft(RichTitleDrafts.fromRichTitle(title));
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());

      objectService().changeRichTitle("vs1", event, null, dispatcher);

      assertEquals("A label that is longer", info().getKpiCard().getLabel());
      assertEquals(content(), height());
   }

   private void format(VSObjectFormatInfoModel old, VSObjectFormatInfoModel format)
      throws Exception
   {
      FormatVSObjectEvent event = new FormatVSObjectEvent();
      event.setObjects(new String[] { "Card1" });
      event.setCharts(new String[0]);
      event.setOrigFormat(old);
      event.setFormat(format);
      new FormatPainterService(
         mock(CoreLifecycleService.class), mock(ChartRegionHandler.class), engine,
         mock(VSObjectModelFactoryService.class), mock(VSBindingService.class),
         mock(VSLayoutService.class)).setFormat("vs1", event, null, dispatcher, "");
   }

   private void resize(int width, int height) throws Exception {
      ResizeVSObjectEvent event = new ResizeVSObjectEvent();
      event.setName("Card1");
      event.setWidth(width);
      event.setHeight(height);
      objectService().resizeObject("vs1", event, null, dispatcher, "");
   }

   private ComposerObjectService objectService() {
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      when(lifecycle.createList(anyBoolean(), any(), any(), any()))
         .thenReturn(new ChangedAssemblyList(false));
      return new ComposerObjectService(
         mock(VSObjectTreeService.class), lifecycle, engine, mock(VSAssemblyInfoHandler.class),
         mock(VSObjectModelFactoryService.class), mock(VSObjectService.class),
         mock(VSCompositionService.class));
   }

   // makes the content higher
   private boolean change() {
      TextVSAssemblyInfo before = KpiCardService.beforeEdit(card);
      info().getKpiCard().setLabel(info().getKpiCard().getLabel() + " and more");
      return KpiCardService.afterEdit(card, before);
   }

   private int content() {
      return info().getCardContentHeight(info().getPixelSize().width);
   }

   private int height() {
      return info().getPixelSize().height;
   }

   private TextVSAssemblyInfo info() {
      return (TextVSAssemblyInfo) card.getVSAssemblyInfo();
   }

   private static class CardAssembly extends TextVSAssembly {
      CardAssembly(Viewsheet vs, String name) {
         super(vs, name);
      }

      @Override
      protected VSAssemblyInfo createInfo() {
         return new CardInfo();
      }
   }

   private static class CardInfo extends TextVSAssemblyInfo {
      @Override
      public int getCardContentHeight(int width) {
         String label = getKpiCard() == null ? null : getKpiCard().getLabel();
         Font font = getFormat() == null ? null : getFormat().getFont();
         return 100 + (label == null ? 0 : 3 * label.length()) +
            (font == null ? 0 : font.getSize()) + Math.max(0, 200 - width);
      }
   }

   private Viewsheet vs;
   private CardAssembly card;
   private final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
   private final ViewsheetService engine = mock(ViewsheetService.class);
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
}
