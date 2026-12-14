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
package inetsoft.web.composer.vs.objects.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.ThreadContext;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The chart's text IDs reach the drawn rich title, its one-line text, the spoken sentence, the
 * footnote and the export, and never reach what the dialog stores.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartRichTitleTranslationTest {
   @BeforeEach
   void setUp() {
      principal = ThreadContext.getContextPrincipal();
      getterKey = Catalog.class.getName() + ".catalogGetter";
      previousGetter = ConfigurationContext.getContext().get(getterKey);
      Catalog.CatalogGetter before = Catalog.getCatalogGetter();
      Catalog.setCatalogGetter((user, type) -> Catalog.REPORT.equals(type) ?
         Catalog.getResCatalog(BUNDLE, Locale.ENGLISH) : before.getCatalog(user, type));

      service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
   }

   @AfterEach
   void tearDown() {
      if(previousGetter == null) {
         ConfigurationContext.getContext().remove(getterKey);
      }
      else {
         ConfigurationContext.getContext().put(getterKey, previousGetter);
      }

      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void drawnOneLineSpokenFootnoteAndExportTranslate() throws Exception {
      setId("Title", "rtTitle");
      setId("Run.r2", "rtRun");
      setId("Info.i", "rtInfo");
      RichTitleDraft draft = draft();
      draft.setInfoFootnote(true);
      draft.setAltText("Sales");

      VSChartModel model = apply(draft, false);

      String drawn = texts(model.getRichTitle());
      assertTrue(drawn.contains("Umsatz"), drawn);
      assertTrue(drawn.contains("gg\u00fc. Q2"), drawn);
      assertFalse(drawn.contains("Revenue"), drawn);
      assertFalse(drawn.contains("vs Q2"), drawn);

      String oneLine = info().getTitle();
      assertTrue(oneLine.contains("Umsatz"), oneLine);
      assertTrue(oneLine.contains("gg\u00fc. Q2"), oneLine);
      assertFalse(oneLine.contains("Revenue"), oneLine);
      assertFalse(oneLine.contains("vs Q2"), oneLine);

      ResolvedFootnote footnote = info().getFootnote(
         info().getPixelSize().width, info().getPixelSize().height, false);
      assertNotNull(footnote, "premise: the chart has a footnote");
      assertTrue(footnote.getText().contains("Hinweis"), footnote.getText());
      assertTrue(footnote.getText().contains("Umsatz"), footnote.getText());

      String exported = texts(info().resolveRichTitle(1000, false, true));
      assertTrue(exported.contains("Umsatz"), exported);
      assertFalse(exported.contains("Revenue"), exported);

      assertEquals("Sales", info().getSpokenTitle());
      setId("SpokenSentence", "rtSentence");
      assertEquals("Satz", info().getSpokenTitle());
   }

   @Test
   void aTitleIdSetBeforeConversionStillShows() throws Exception {
      assertNull(info().getRichTitle(), "premise: a plain chart");
      setId("Title", "rtTitle");

      VSChartModel model = apply(RichTitleDrafts.fromPlain(info().getTitleValue()), false);

      assertNotNull(info().getRichTitle(), "premise: the chart is rich now");
      String drawn = texts(model.getRichTitle());
      assertTrue(drawn.contains("Umsatz"), drawn);
   }

   @Test
   void convertToPlainStoresTheAuthorsText() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft()));
      setId("Title", "rtTitle");
      setId("Run.r2", "rtRun");
      VSCompositeFormat format = info().getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
      String authors = RichTitleText.plainValue(info().getRichTitle(), format);
      assertTrue(authors.contains("Revenue"), "premise: the author's text: " + authors);

      apply(null, true);

      assertNull(info().getRichTitle());
      assertEquals(authors, info().getTitleValue());
      assertFalse(info().getTitleValue().contains("Umsatz"), info().getTitleValue());
      assertFalse(info().getTitleValue().contains("gg\u00fc"), info().getTitleValue());
   }

   @Test
   void aKeyChangeMissesTheCache() throws Exception {
      setId("Run.r2", "rtRun");
      apply(draft(), false);

      String before = texts(info().resolveRichTitle(1000, false));
      assertTrue(before.contains("gg\u00fc. Q2"), before);

      setId("Run.r2", "rtOther");

      String after = texts(info().resolveRichTitle(1000, false));
      assertTrue(after.contains("Anders"), after);
      assertFalse(after.contains("gg\u00fc. Q2"), after);
   }

   @Test
   void aTextIdWithoutATranslationShowsTheAuthorsText() throws Exception {
      apply(draft(), false);

      for(String id : new String[] { "rtMissing", "" }) {
         setId("Run.r2", id);

         String drawn = texts(info().resolveRichTitle(1000, false));
         assertTrue(drawn.contains("vs Q2"), "[" + id + "] " + drawn);
         assertFalse(drawn.contains("rtMissing"), "[" + id + "] " + drawn);
      }
   }

   @Test
   void chart10KeysNeverReachChart1() throws Exception {
      apply(draft(), false);
      ids().setLocalID("Chart10^_^Run.r2", "rtRun");

      String drawn = texts(info().resolveRichTitle(1000, false));

      assertTrue(drawn.contains("vs Q2"), drawn);
      assertFalse(drawn.contains("gg\u00fc"), drawn);
   }

   @Test
   void aPunctuatedTextIdReadsTheWholeTranslation() throws Exception {
      apply(draft(), false);
      String[][] cases = {
         { "Revenue (YTD)", "Umsatz (lfd. Jahr)" },
         { "Net revenue: Q3", "Nettoumsatz: Q3" },
         { "vs. Q2", "ggue. Q2" }
      };

      for(String[] c : cases) {
         setId("Run.r2", c[0]);

         String drawn = texts(info().resolveRichTitle(1000, false));
         assertTrue(drawn.contains(c[1]), "[" + c[0] + "] " + drawn);
      }
   }

   @Test
   void aPlainChartKeepsTheCatalogLookupForAPunctuatedId() {
      assertNull(info().getRichTitle(), "premise: a plain chart");
      setId("Title", "Net revenue: Q3");

      assertEquals(inetsoft.util.Tool.localizeTextID("Net revenue: Q3"), info().getTitle());
   }

   @Test
   void aPlainChartTranslatesAsToday() {
      assertNull(info().getRichTitle(), "premise: a plain chart");
      setId("Title", "rtTitle");

      assertEquals("Umsatz", info().getTitle());
   }

   // a title "Revenue" then " vs Q2" and an info symbol, in the browser's form
   private static RichTitleDraft draft() throws Exception {
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("Revenue"));
      ArrayNode runs = (ArrayNode) tree.get("cells").get(0).get("runs");
      runs.add(run("text", "r2", " vs Q2"));
      ObjectNode info = run("symbol", "i", "");
      info.put("shape", "INFO");
      info.put("tooltip", "Note");
      runs.add(info);
      return MAPPER.treeToValue(tree, RichTitleDraft.class);
   }

   private static ObjectNode run(String type, String id, String value) {
      ObjectNode run = MAPPER.createObjectNode();
      run.put("type", type);
      run.put("id", id);
      run.put("value", value);
      return run;
   }

   private static String texts(ResolvedRichTitle title) {
      assertNotNull(title, "premise: a resolved title");
      StringBuilder text = new StringBuilder();

      for(ResolvedCell cell : title.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               text.append(run.getText() == null ? "" : run.getText());
            }
         }
      }

      return text.toString();
   }

   private void setId(String child, String id) {
      ids().setLocalID(CHART + "^_^" + child, id);
   }

   private inetsoft.uql.viewsheet.ViewsheetInfo ids() {
      return composer.getRuntimeViewsheet().getViewsheet().getViewsheetInfo();
   }

   private VSChartModel apply(RichTitleDraft draft, boolean toPlain) throws Exception {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(draft);
      event.setToPlain(toPlain);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      service.changeRichTitle(composer.getRuntimeId(), event, null, dispatcher);

      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(commands.capture());
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(VSChartModel.class::isInstance)
         .map(VSChartModel.class::cast)
         .reduce((a, b) -> b)
         .orElseThrow(() -> new AssertionError("no chart refresh was sent"));
   }

   private ChartVSAssemblyInfo info() {
      ChartVSAssembly chart =
         (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   private ComposerObjectService service;
   private Principal principal;
   private String getterKey;
   private Object previousGetter;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String BUNDLE = "inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle";
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
