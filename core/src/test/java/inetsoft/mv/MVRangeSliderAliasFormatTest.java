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
package inetsoft.mv;

import inetsoft.mv.MVDef.MVContainer;
import inetsoft.mv.data.*;
import inetsoft.mv.fs.BlockFile;
import inetsoft.mv.fs.internal.CacheBlockFile;
import inetsoft.report.*;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.*;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.lens.DefaultTableDataDescriptor;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.ThreadContext;
import inetsoft.web.composer.vs.objects.controller.VSTableService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.Principal;
import java.text.DecimalFormat;
import java.text.Format;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82591: a range slider that the viewer's Filter action adds on a crosstab measure
 * (Sum of an Integer or Long column with a #,##0 format) lost the format when the crosstab
 * hits a materialized view, so its labels read 3000 instead of 3,000.
 *
 * <p>Runs the live path with the real classes: a crosstab in a {@link ViewsheetSandbox}, the
 * adhoc slider built as {@code ComposerAdhocFilterService.addFilter} builds it (source is the
 * crosstab), {@link TimeSliderVSAQuery}, and a detail or aggregated MV built by
 * {@link MVBuilder} and queried through {@code MVTransformer}/{@code MVAssetQuery}/
 * {@link MVQueryBuilder}/{@link MVQuery}/{@link SubMVQuery}. Only the MV manager/storage beans
 * and the MV executor (which runs the MV job's steps in process instead of on the job pool)
 * are test doubles.
 *
 * <p>The MV returns the Sum as a Double while the slider's {@code __MAX/__MIN} alias columns
 * keep the measure's Integer/Long type, so the alias is computed by a FormulaTableLens, which
 * did not look up the aliased column's format. A Double measure (a plain column map) and the
 * no-MV case are controls.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  MVRangeSliderAliasFormatTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVRangeSliderAliasFormatTest {
   static final MVManager MGR = mock(MVManager.class);
   static final MVStorage STORAGE = mock(MVStorage.class);

   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return MGR;
      }

      @Bean
      public MVStorage mvStorage() {
         return STORAGE;
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }
   }

   @BeforeEach
   void savePrincipal() {
      principal = ThreadContext.getContextPrincipal();
   }

   @AfterEach
   void cleanup() {
      if(box != null) {
         box.dispose();
         box = null;
      }

      if(factoryRef != null) {
         factoryRef.set(oldFactory);
         factoryRef = null;
      }

      for(BlockFile file : files) {
         SubMV.removeMap(file);
         file.delete();
      }

      files.clear();
      subs.clear();
      reset(MGR, STORAGE);
      ThreadContext.setContextPrincipal(principal);
   }

   @ParameterizedTest(name = "{0} measure, {1}")
   @CsvSource({
      // the failing cases: the MV Sum is a Double, the alias keeps the Integer/Long type
      "integer, detailMV",
      "integer, aggregatedMV",
      "long, detailMV",
      "long, aggregatedMV",
      // controls: no MV, and a Double measure (same type, plain column map)
      "integer, noMV",
      "long, noMV",
      "double, noMV",
      "double, detailMV",
      "double, aggregatedMV",
   })
   void adhocRangeSliderKeepsMeasureFormat(String type, String mode) throws Exception {
      boolean useMV = !"noMV".equals(mode);
      boolean aggregatedMV = "aggregatedMV".equals(mode);
      Object[][] rows = rows(type);

      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "T");
      XEmbeddedTable edata = new XEmbeddedTable(
         new String[] { XSchema.STRING, type, XSchema.STRING }, rows);
      edata.setXMetaInfo(QP, meta());
      table.setEmbeddedData(edata);
      ws.addAssembly(table);

      Viewsheet vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);

      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "C");
      crosstab.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "T"));
      VSCrosstabInfo cinfo = crosstab.getVSCrosstabInfo();
      VSDimensionRef dim = new VSDimensionRef(new ColumnRef(new AttributeRef(null, "Category")));
      dim.setGroupColumnValue("Category");
      cinfo.setDesignRowHeaders(new DataRef[] { dim });
      VSAggregateRef agg = new VSAggregateRef();
      agg.setColumnValue(QP);
      agg.setFormulaValue("Sum");
      cinfo.setDesignAggregates(new DataRef[] { agg });
      vs.addAssembly(crosstab);

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "test/MVRangeSliderAliasFormat", null);
      vs.setEntry(entry);

      if(useMV) {
         buildMV(rows, type, aggregatedMV);
         when(MGR.findRuntimeMV(any(), any(), any(), eq("T"), any(), any(), anyBoolean()))
            .thenAnswer(inv -> new RuntimeMV(entry, vs, inv.getArgument(2), "T", MVNAME,
                                             false, 0L, null));
         when(MGR.get(MVNAME)).thenReturn(def);
         when(STORAGE.get(anyString(), any())).thenReturn(mv);
         when(STORAGE.get(anyString())).thenReturn(mv);
         installInProcessMVExecutor();
      }

      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);

      TableLens cdata = (TableLens) box.getData("C");
      cdata.moreRows(TableLens.EOT);

      // the cell ref the viewer's Filter action takes from the crosstab measure cell
      VSTableLens vlens = box.getVSTableLens("C", false);
      TableDataPath tpath = vlens.getTableDataPath(1, 1);
      DataRef column = VSTableService.getCrosstabCellDataRef(
         crosstab.getVSCrosstabInfo(), tpath, 1, 1, true);
      assertNotNull(column, "crosstab measure cell ref");

      // as ComposerAdhocFilterService.addFilter + VSTableService.createSelectionVSAssembly
      AttributeRef attr = new AttributeRef(
         column.getRefType() == XSourceInfo.MODEL ? null : column.getEntity(),
         column.getAttribute());
      attr.setRefType(column.getRefType());
      ColumnRef colref = new ColumnRef(attr);
      colref.setDataType(column.getDataType());
      colref.setAlias(null);
      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "RangeSlider1");
      SingleTimeInfo tinfo = new SingleTimeInfo();
      tinfo.setDataRef(colref);
      tinfo.setRangeTypeValue(TimeInfo.NUMBER);
      slider.setTimeInfo(tinfo);
      slider.setTableNames(Collections.singletonList("C"));
      slider.setSourceType(XSourceInfo.VS_ASSEMBLY);
      slider.setTableName("C");
      slider.initDefaultFormat();
      ((SelectionVSAssemblyInfo) slider.getVSAssemblyInfo()).setCreatedByAdhoc(true);
      ((SelectionVSAssemblyInfo) slider.getVSAssemblyInfo()).setAdhocFilter(true);
      vs.addAssembly(slider);

      TimeSliderVSAQuery query = new TimeSliderVSAQuery(box, "RangeSlider1");
      Object data = query.getData();

      if(useMV) {
         assertTrue(mvExecuted, "the crosstab's table must be answered by the MV");
      }

      assertEquals("#,##0", pattern(slider.getDefaultFormat()),
                   "slider default format of Sum(" + QP + ")");

      query.refreshSelectionValue(data);
      SelectionList slist = slider.getSelectionList();
      assertNotNull(slist, "slider selection list");
      assertTrue(slist.getSelectionValueCount() > 1, "slider ticks");
      // Sum by Category: A = 3000, B = 3650, C = 6950
      assertEquals("3,000", slist.getSelectionValue(0).getLabel(), "first slider label");
      assertEquals("6,950", slist.getSelectionValue(slist.getSelectionValueCount() - 1)
         .getLabel(), "last slider label");
   }

   private static Object[][] rows(String type) {
      int[] qp = { 1000, 3650, 2000, 5100, 1850 };
      String[] cat = { "A", "B", "A", "C", "C" };
      String[] region = { "E", "W", "W", "E", "E" };
      Object[][] rows = new Object[qp.length + 1][];
      rows[0] = new Object[] { "Category", QP, "Region" };

      for(int i = 0; i < qp.length; i++) {
         Object v = XSchema.INTEGER.equals(type) ? (Object) qp[i] :
            XSchema.LONG.equals(type) ? (Object) (long) qp[i] : (Object) (double) qp[i];
         rows[i + 1] = new Object[] { cat[i], v, region[i] };
      }

      return rows;
   }

   private void buildMV(Object[][] rows, String type, boolean aggregated) throws Exception {
      List<MVColumn> cols = new ArrayList<>();
      cols.add(new MVColumn(column("Category", XSchema.STRING), true));
      cols.add(new MVColumn(column(QP, type), false));
      cols.add(new MVColumn(column("Region", XSchema.STRING), true));
      def = new MVDef();
      def.container = new MVContainer(cols, null);
      // a viewsheet MV (MVDef.isWSMV() is vsId == null), and AssetDataCache needs mvname
      Field vsIdField = MVDef.class.getDeclaredField("vsId");
      vsIdField.setAccessible(true);
      vsIdField.set(def, "1^128^__NULL__^test/MVRangeSliderAliasFormat");
      Field nameField = MVDef.class.getDeclaredField("mvname");
      nameField.setAccessible(true);
      nameField.set(def, MVNAME);

      // the source the MV is built from carries the column's meta, as a database query does
      DefaultTableLens src = new DefaultTableLens(rows) {
         @Override
         public TableDataDescriptor getDescriptor() {
            return new DefaultTableDataDescriptor(this) {
               @Override
               public XMetaInfo getXMetaInfo(TableDataPath path) {
                  return path.getPath().length == 1 && QP.equals(path.getPath()[0]) ?
                     meta() : null;
               }

               @Override
               public boolean containsFormat() {
                  return true;
               }
            };
         }
      };

      MVBuilder builder = new MVBuilder(src, def, aggregated, null);
      Iterator<SubMV> it = builder.getSubMVs();

      while(it.hasNext()) {
         SubMV sub = it.next();
         BlockFile file = new CacheBlockFile("MVRangeSliderAliasFormat-" +
                                             UUID.randomUUID() + ".dat");
         files.add(file);
         sub.write(file);
         subs.add(SubMV.get(file));
      }

      mv = builder.getMV();
   }

   /**
    * Swap the local MV factory (MVTool.LOCAL_MV_FACTORY; a static mock of MVTool does not reach
    * the query threads) for one whose executor runs the MV job in process.
    */
   @SuppressWarnings("unchecked")
   private void installInProcessMVExecutor() throws Exception {
      Field f = MVTool.class.getDeclaredField("LOCAL_MV_FACTORY");
      f.setAccessible(true);
      factoryRef = (AtomicReference<MVFactory>) f.get(null);
      oldFactory = factoryRef.get();
      MVFactory fake = mock(MVFactory.class);
      when(fake.newExecutor(any(), any(), any(), any()))
         .thenAnswer(inv -> new InProcessExecutor(inv.getArgument(0), inv.getArgument(2),
                                                  inv.getArgument(3)));
      factoryRef.set(fake);
   }

   /** MVJob + SubMVTask + MVReduceTask, run in process over the in-memory sub MVs. */
   private class InProcessExecutor implements MVExecutor {
      InProcessExecutor(TableAssembly table, VariableTable vars, XPrincipal user) {
         this.table = table;
         this.vars = vars;
         this.user = user;
      }

      @Override
      public XTable getData() throws Exception {
         MVQueryBuilder builder = new MVQueryBuilder(table, mv, vars, user, null);
         MVQuery query = builder.getQuery();
         SubMVQuery squery = builder.getSubQuery();

         for(int i = 0; i < subs.size(); i++) {
            SubMVQuery sq = (SubMVQuery) squery.clone();
            sq.setBlockIndex(i);
            query.add("b" + i, sq.execute(subs.get(i)));
         }

         query.complete(true);
         XTable data = query.getData();
         data.moreRows(XTable.EOT);
         mvExecuted = true;
         return data;
      }

      @Override
      public void cancel() {
      }

      private final TableAssembly table;
      private final VariableTable vars;
      private final XPrincipal user;
   }

   private static String pattern(Format fmt) {
      return fmt instanceof DecimalFormat ? ((DecimalFormat) fmt).toPattern() :
         fmt == null ? null : fmt.getClass().getSimpleName() + ":" + fmt;
   }

   private static XMetaInfo meta() {
      XMetaInfo m = new XMetaInfo();
      m.setXFormatInfo(new XFormatInfo(TableFormat.DECIMAL_FORMAT, "#,##0"));
      return m;
   }

   private static ColumnRef column(String name, String type) {
      AttributeRef attr = new AttributeRef(null, name);
      attr.setDataType(type);
      ColumnRef ref = new ColumnRef(attr);
      ref.setDataType(type);
      return ref;
   }

   // an entity-qualified header, as a logical-model column (Order Model's Product:Quantity...)
   private static final String QP = "Product:QP";
   private static final String MVNAME = "MVRangeSliderAliasFormatMV";
   private AtomicReference<MVFactory> factoryRef;
   private MVFactory oldFactory;
   private volatile boolean mvExecuted;
   private ViewsheetSandbox box;
   private MV mv;
   private MVDef def;
   private Principal principal;
   private final List<SubMV> subs = new ArrayList<>();
   private final List<BlockFile> files = new ArrayList<>();
}
