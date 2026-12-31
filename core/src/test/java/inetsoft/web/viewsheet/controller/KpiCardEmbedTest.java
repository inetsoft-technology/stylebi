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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.util.*;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.messaging.MessageAttributes;
import inetsoft.web.messaging.MessageContextHolder;
import inetsoft.web.viewsheet.command.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.event.RefreshVSAssemblyEvent;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.GenericMessage;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The value of a KPI card on a host page. The page refreshes the card as soon as it knows the
 * runtime id, while the dashboard still opens and has not read the value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardEmbedTest {
   @BeforeEach
   void setUp() throws Exception {
      principal = ThreadContext.getContextPrincipal();
      Viewsheet vs = (Viewsheet) chart.vs().clone();
      ChartVSAssembly source = (ChartVSAssembly) vs.getAssembly(TitleRunScriptFixture.CHART);
      add(vs, source, CARD, true);
      add(vs, source, TEXT, false);
      // the card is reset through the list, before its query
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "Regions");
      list.setTableName(source.getTableName());
      list.setDataRef(new ColumnRef(new AttributeRef(null, "Region")));
      vs.addAssembly(list);
      chart.rvs().getAssetRepository().setSheet(ENTRY, vs, principal, true);
      AssetDataCache.getCache().clear();
   }

   @AfterEach
   void close() throws Exception {
      if(runtimeId != null) {
         engine.closeViewsheet(runtimeId, principal);
      }

      ThreadContext.setContextPrincipal(principal);
   }

   @ParameterizedTest
   @ValueSource(strings = { CARD, TEXT })
   void aRefreshBeforeTheOpenReadsTheValue(String name) throws Exception {
      List<String> refreshed = new ArrayList<>();
      List<String> opened = new ArrayList<>();

      // the whole refresh runs between the runtime id and the first read of the open
      open(name, opened, id -> refresh(id, name, refreshed));

      assertFalse(refreshed.isEmpty(), "premise: the refresh sends the object");
      assertFalse(opened.isEmpty(), "premise: the open sends the object");

      for(List<String> texts : List.of(refreshed, opened)) {
         for(String text : texts) {
            assertTrue(text.endsWith(VALUE), name + ": " + refreshed + " then " + opened);
         }
      }
   }

   // the card's view of a request whose read was cancelled must not count as the newer one's
   @Test
   void theNewerRequestRunsTheView() throws Exception {
      open(CARD, new ArrayList<>(), id -> { });
      ViewsheetSandbox box = rvs().getViewsheetSandbox().orElseThrow();
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) rvs().getViewsheet().getAssembly(CARD).getInfo();
      info.getRichTitle().resetRuntimeValues();
      info.setValue(null);
      info.setCardData(null);
      box.resetDataMap(CARD);
      unmark(box);
      ViewsheetSandbox cancelled = Mockito.spy(box);
      doThrow(new ChangeCancelledException(new CancelledException()))
         .when(cancelled).getData(CARD);

      cancelled.executeView(CARD, false);
      assertEquals("New MRR\n\u2014", info.getText(), "premise: nothing was read");
      box.executeView(CARD, false);

      assertEquals("New MRR\n" + VALUE, info.getText());
   }

   @Test
   void aFailedQueryLeavesNoValueAndRunsTheScript() throws Exception {
      open(CARD, new ArrayList<>(), id -> { });
      ViewsheetSandbox box = rvs().getViewsheetSandbox().orElseThrow();
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) rvs().getViewsheet().getAssembly(CARD).getInfo();
      assertEquals("New MRR\n" + VALUE, info.getText(), "premise");
      info.setScript("foreground = 'red'");
      info.setScriptEnabled(true);
      info.getScalarBindingInfo().setTableName("nosuch");
      box.resetDataMap(CARD);

      box.executeView(CARD, true);

      assertEquals("New MRR\n\u2014", info.getText());
      assertEquals(Color.RED, info.getFormat().getForeground());
   }

   private static void unmark(ViewsheetSandbox box) throws Exception {
      java.lang.reflect.Field field = ViewsheetSandbox.class.getDeclaredField("vset");
      field.setAccessible(true);
      ((Set<?>) field.get(box)).remove(CARD);
   }

   private static void add(Viewsheet vs, ChartVSAssembly source, String name, boolean card) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();
      info.setPixelOffset(new Point(20, card ? 900 : 1100));
      info.setPixelSize(SIZE);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setType(SourceInfo.ASSET);
      binding.setTableName(source.getTableName());
      binding.setColumnValue(source.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      info.setScalarBindingInfo(binding);

      if(card) {
         KpiCard settings = new KpiCard();
         settings.setLabel("New MRR");
         info.setKpiCard(settings);
         info.setRichTitle(KpiCardLayouts.build(settings));
      }

      vs.addAssembly(text);
   }

   private void open(String name, List<String> texts, Request atRuntimeId) throws Exception {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ENTRY.toIdentifier());
      event.setViewer(true);
      event.setEmbed(true);
      event.setEmbedAssemblyName(name);
      event.setEmbedAssemblySize(SIZE);
      event.setWidth(SIZE.width);
      event.setHeight(SIZE.height);
      event.setDisableParameterSheet(true);
      send(dispatcher -> openController.openViewsheet(event, principal, dispatcher, URI),
           name, texts, atRuntimeId);
   }

   private void refresh(String id, String name, List<String> texts) throws Exception {
      RefreshVSAssemblyEvent event = RefreshVSAssemblyEvent.builder()
         .vsRuntimeId(id).assemblyName(name).embed(true).assemblySize(SIZE).build();
      VSRefreshService service = new VSRefreshService(
         coreLifecycleService, engine, treeService, bookmarkService, parameterService,
         sessionService);
      ExecutorService thread = Executors.newSingleThreadExecutor();

      try {
         thread.submit(() -> {
            ThreadContext.setContextPrincipal(principal);
            send(dispatcher -> service.refreshVsAssembly(id, event, dispatcher, URI, principal),
                 name, texts, null);
            return null;
         }).get(60, TimeUnit.SECONDS);
      }
      finally {
         thread.shutdownNow();
      }
   }

   private void send(Sending sending, String name, List<String> texts, Request atRuntimeId)
      throws Exception
   {
      MessageAttributes attributes = new MessageAttributes(new GenericMessage<>("test"));
      StompHeaderAccessor header = attributes.getHeaderAccessor();
      header.setUser(principal);
      MessageContextHolder.setMessageAttributes(attributes);

      try {
         sending.send(new CommandDispatcher(header, mock(CommandDispatcherService.class), null) {
            @Override
            public void sendCommand(String assembly, ViewsheetCommand command) {
               if(command instanceof SetRuntimeIdCommand set && atRuntimeId != null) {
                  runtimeId = set.getRuntimeId();

                  try {
                     atRuntimeId.run(runtimeId);
                  }
                  catch(Exception ex) {
                     throw new IllegalStateException(ex);
                  }
               }

               Object model = command instanceof AddVSObjectCommand add ? add.getModel() :
                  command instanceof RefreshVSObjectCommand refresh ? refresh.getInfo() : null;

               if(model instanceof VSTextModel text && name.equals(text.getAbsoluteName())) {
                  texts.add(text.getText());
               }
            }

            @Override
            public void flush() {
            }
         });
      }
      finally {
         MessageContextHolder.setMessageAttributes(null);
      }
   }

   private RuntimeViewsheet rvs() throws Exception {
      return engine.getViewsheet(runtimeId, principal);
   }

   private interface Request {
      void run(String id) throws Exception;
   }

   private interface Sending {
      void send(CommandDispatcher dispatcher) throws Exception;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private Principal principal;
   private String runtimeId;
   @Autowired
   private ViewsheetService engine;
   @Autowired
   private OpenViewsheetController openController;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectTreeService treeService;
   @Autowired
   private VSBookmarkService bookmarkService;
   @Autowired
   private ParameterService parameterService;
   @Autowired
   private XSessionService sessionService;
   private static final String CARD = "Card1";
   private static final String TEXT = "Text1";
   private static final String VALUE = "17656854";
   private static final String URI = "http://localhost:8080/sree/";
   private static final Dimension SIZE = new Dimension(260, 130);
   private static final AssetEntry ENTRY =
      AssetEntry.createAssetEntry("1^128^__NULL__^KpiCardEmbed");
}
