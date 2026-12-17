/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XConstants;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.erm.DataRef;
import inetsoft.util.ThreadContext;
import inetsoft.web.viewsheet.event.VSClearInteractionEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.sree.UserEnv;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.when;

/**
 * Bug #84063: "Clear filters" must take a drilled chart back to the date level it was opened
 * at. {@code RuntimeViewsheet.getOriginalViewsheet()} used to be a clone of the live,
 * already drilled viewsheet, so only the filter was removed and the day level stayed.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class,
                                  VSClearInteractionServiceTest.LockConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSClearInteractionServiceTest {
   /** Going to a bookmark locks it. */
   @org.springframework.context.annotation.Configuration
   static class LockConfig {
      @org.springframework.context.annotation.Bean
      BookmarkLockManager bookmarkLockManager() {
         return mock(BookmarkLockManager.class);
      }
   }

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private RuntimeViewsheet rvs;

   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      if(rvs != null) {
         rvs.getViewsheetSandbox().ifPresent(b -> b.dispose());
      }

      fixture.tearDown();
   }

   /** A runtime viewsheet that already holds a chart with the date on X at Month level. */
   private ChartVSAssembly open() throws Exception {
      return open(false);
   }

   /** @param annotationsOff open as a user whose annotation property is off. */
   private ChartVSAssembly open(boolean annotationsOff) throws Exception {
      Viewsheet vs = new Viewsheet();
      java.lang.reflect.Field ws = Viewsheet.class.getDeclaredField("ws");
      ws.setAccessible(true);
      ws.set(vs, new inetsoft.uql.asset.Worksheet());
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSChartInfo().addXField(dateDim(XConstants.MONTH_DATE_GROUP));
      vs.addAssembly(chart);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84063", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      entry.setProperty("viewer", "true");
      try(MockedStatic<UserEnv> env = mockStatic(UserEnv.class, CALLS_REAL_METHODS)) {
         if(annotationsOff) {
            env.when(() -> UserEnv.getProperty(any(), eq("annotation"), any())).thenReturn("false");
         }

         rvs = new RuntimeViewsheet(entry, vs, ThreadContext.getPrincipal(),
                                    repository(), mock(WorksheetService.class),
                                    null, true);
      }

      rvs.setID("bug-84063");

      // the live viewsheet is the one the runtime holds, not necessarily the one passed in
      return (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1");
   }

   private static VSChartDimensionRef dateDim(int level) {
      ColumnRef date = new ColumnRef(new AttributeRef(null, "Date"));
      date.setDataType(XSchema.DATE);
      VSChartDimensionRef dim = new VSChartDimensionRef(date);
      dim.setGroupColumnValue("Date");
      dim.setDateLevelValue(level + "");
      dim.setTimeSeries(true);

      return dim;
   }

   private static int xLevel(ChartVSAssembly chart) {
      return ((VSChartDimensionRef) chart.getVSChartInfo().getXField(0)).getDateLevel();
   }

   /** What a date drill filter does: the X field goes to the next level, with a condition. */
   private static void drillFilter(ChartVSAssembly chart) {
      chart.getVSChartInfo().setXField(0, dateDim(XConstants.DAY_DATE_GROUP));
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("2024-10");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new ColumnRef(new AttributeRef(null, "Date")), cond, 0));
      chart.getChartInfo().getDrillFilterInfo().setDrillFilterConditionList("Date", list);
   }

   @Test
   void originalViewsheetKeepsTheOpenedDateLevelAfterADrill() throws Exception {
      ChartVSAssembly chart = open();
      assertEquals(XConstants.MONTH_DATE_GROUP, xLevel(chart));

      drillFilter(chart);
      assertEquals(XConstants.DAY_DATE_GROUP, xLevel(chart));

      ChartVSAssembly original = (ChartVSAssembly) rvs.getOriginalViewsheet().getAssembly("Chart1");
      assertEquals(XConstants.MONTH_DATE_GROUP, xLevel(original),
                   "the original viewsheet must not follow the live drill");
   }

   @Test
   void clearFiltersReturnsTheChartToTheOpenedDateLevel() throws Exception {
      ChartVSAssembly chart = open();
      drillFilter(chart);
      assertTrue(chart.hasDrillFilter());

      clear();
      assertClearedToMonth();
   }

   /** Undo swaps the live viewsheet (setViewsheet); a later drill and Clear must still work. */
   @Test
   void clearFiltersAfterDrillUndoDrillReturnsToTheOpenedDateLevel() throws Exception {
      ChartVSAssembly chart = open();
      drillFilter(chart);
      // undo: the runtime viewsheet is replaced by a copy of the state before the drill
      rvs.setViewsheet(rvs.getOriginalViewsheet());
      ChartVSAssembly again = (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1");
      assertEquals(XConstants.MONTH_DATE_GROUP, xLevel(again));

      drillFilter(again);
      assertTrue(again.hasDrillFilter());

      clear();
      assertClearedToMonth();
   }

   /** Home goes back to the opened state, but the annotation flag is the user's, not a bookmark's. */
   @Test
   void homeAfterADrillKeepsTheOpenedLevelAndTheUsersAnnotationSetting() throws Exception {
      ChartVSAssembly chart = open(true);
      assertFalse(rvs.getViewsheet().getAnnotationsVisible());
      drillFilter(chart);

      IdentityID user = new IdentityID("admin", OrganizationManager.getInstance().getCurrentOrgID());
      rvs.gotoBookmark(inetsoft.uql.viewsheet.VSBookmark.HOME_BOOKMARK, user, null);

      ChartVSAssembly live = (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1");
      assertEquals(XConstants.MONTH_DATE_GROUP, xLevel(live));
      assertFalse(rvs.getViewsheet().getAnnotationsVisible(),
                  "Home must not turn annotations back on for a user who turned them off");
   }

   /**
    * The live path: a drill filter on the chart also replaces the date field of a crosstab over
    * the same source (VSDrillHandler), and the crosstab itself carries no filter.
    */
   @Test
   void clearFiltersReturnsACrosstabDrilledAlongWithTheChartToTheOpenedDateLevel() throws Exception {
      Viewsheet vs = new Viewsheet();
      java.lang.reflect.Field ws = Viewsheet.class.getDeclaredField("ws");
      ws.setAccessible(true);
      ws.set(vs, new inetsoft.uql.asset.Worksheet());
      SourceInfo source = new SourceInfo(inetsoft.uql.util.XSourceInfo.ASSET, null, "T1");
      ChartVSAssembly chart0 = new ChartVSAssembly(vs, "Chart1");
      chart0.setSourceInfo((SourceInfo) source.clone());
      chart0.getVSChartInfo().addXField(dateDim(XConstants.MONTH_DATE_GROUP));
      vs.addAssembly(chart0);
      CrosstabVSAssembly x = new CrosstabVSAssembly(vs, "Crosstab1");
      x.setSourceInfo((SourceInfo) source.clone());
      x.getVSCrosstabInfo().setDesignRowHeaders(new DataRef[] { crossDim(XConstants.MONTH_DATE_GROUP) });
      vs.addAssembly(x);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84063x", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      entry.setProperty("viewer", "true");
      rvs = new RuntimeViewsheet(entry, vs, ThreadContext.getPrincipal(),
                                 repository(), mock(WorksheetService.class), null, true);
      rvs.setID("bug-84063");
      ChartVSAssembly chart = (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1");
      CrosstabVSAssembly live = (CrosstabVSAssembly) rvs.getViewsheet().getAssembly("Crosstab1");

      drillFilter(chart);
      live.getVSCrosstabInfo().setDesignRowHeaders(new DataRef[] { crossDim(XConstants.DAY_DATE_GROUP) });
      live.getVSCrosstabInfo().setRuntimeRowHeaders(new DataRef[] { crossDim(XConstants.DAY_DATE_GROUP) });
      assertFalse(live.hasDrillFilter());

      clear();

      CrosstabVSAssembly after = (CrosstabVSAssembly) rvs.getViewsheet().getAssembly("Crosstab1");
      assertEquals(XConstants.MONTH_DATE_GROUP,
                   ((VSDimensionRef) after.getVSCrosstabInfo().getDesignRowHeaders()[0]).getDateLevel(),
                   "Bug #84063: a crosstab drilled along with the chart must return to Month");
      assertEquals(XConstants.MONTH_DATE_GROUP, xLevel(
         (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1")));
   }

   /** A repository whose users have an empty bookmark set, so Home has no stored bookmark. */
   private static AssetRepository repository() throws Exception {
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getVSBookmark(any(), any())).thenAnswer(inv -> new VSBookmark());
      when(rep.getVSBookmark(any(), any(), anyBoolean())).thenAnswer(inv -> new VSBookmark());

      return rep;
   }

   private static VSDimensionRef crossDim(int level) {
      ColumnRef date = new ColumnRef(new AttributeRef(null, "Date"));
      date.setDataType(XSchema.DATE);
      VSDimensionRef dim = new VSDimensionRef();
      dim.setDataRef(date);
      dim.setGroupColumnValue("Date");
      dim.setDataType(XSchema.DATE);
      dim.setDateLevelValue(level + "");

      return dim;
   }

   private CoreLifecycleService clear() throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet(eq(rvs.getID()), any())).thenReturn(rvs);
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      when(lifecycle.createList(anyBoolean(), any(), any(), any()))
         .thenReturn(new ChangedAssemblyList());
      VSClearInteractionService service = new VSClearInteractionService(lifecycle, viewsheetService);

      service.eventHandler(rvs.getID(), new VSClearInteractionEvent(), null,
                           ThreadContext.getPrincipal(), mock(CommandDispatcher.class));
      return lifecycle;
   }

   /**
    * Bug #83952: clearing a drill filter changes only the assemblies on the source of the filter,
    * so a chart on another source is left alone instead of the whole viewsheet being reset.
    */
   @Test
   void clearFiltersProcessesOnlyTheAssembliesOnTheClearedSource() throws Exception {
      ChartVSAssembly chart = open();
      Viewsheet vs = rvs.getViewsheet();
      chart.setSourceInfo(new SourceInfo(inetsoft.uql.util.XSourceInfo.ASSET, null, "Sales"));
      ChartVSAssembly same = new ChartVSAssembly(vs, "Chart2");
      same.setSourceInfo(new SourceInfo(inetsoft.uql.util.XSourceInfo.ASSET, null, "Sales"));
      vs.addAssembly(same);
      ChartVSAssembly other = new ChartVSAssembly(vs, "Chart3");
      other.setSourceInfo(new SourceInfo(inetsoft.uql.util.XSourceInfo.ASSET, null, "Orders"));
      vs.addAssembly(other);
      drillFilter(chart);

      CoreLifecycleService lifecycle = clear();

      verify(lifecycle).execute(eq(rvs), anyString(), any(), eq(java.util.Set.of("Chart1", "Chart2")),
                                eq(VSAssembly.INPUT_DATA_CHANGED), any());
      verify(lifecycle, never()).refreshViewsheet(any(), anyString(), any(), any(), anyBoolean(),
                                                  anyBoolean(), anyBoolean(), any());
   }

   private void assertClearedToMonth() {
      ChartVSAssembly live = (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1");
      assertFalse(live.hasDrillFilter());
      assertEquals(XConstants.MONTH_DATE_GROUP, xLevel(live),
                   "Bug #84063: Clear filters must restore the Month level, not leave Day");
   }
}
