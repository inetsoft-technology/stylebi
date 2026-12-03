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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.report.internal.binding.ExpertNamedGroupInfo;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.RangeCondition;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionTreeVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82639: a selection list item whose text is "null" was decoded as a real null, so
 * selecting it returned the NULL rows; in a tree the value was decoded twice and the second
 * decoding dropped it, leaving a valueless "=" (all rows pushed to SQL, no rows in memory).
 * Bug #82640: the blank item of a string column (it stands for '' and NULL) built a single
 * "IS NULL", which in memory, on an MV and on Oracle also matches '', but pushed to another
 * database matches NULL only.
 *
 * <p>The conditions come from the real selection assemblies' {@code getConditionList()} and are
 * set as the pre-runtime condition of a table, as ViewsheetSandbox does, then run through the
 * real AssetQuerySandbox: on a SQL-bound Derby table (pushed into the SQL) and on an embedded
 * table with the same rows (evaluated in memory). Both must give the same rows.
 *
 * <p>Bug #82547: a user "is null" / "is not null" in memory treated '' as null, while pushed into
 * the SQL it does not. A blank cell or member that the product turns into a condition (a manual
 * named group member, table show details) stands for '' and null, so it is built as
 * "is null or = ''". The '' and the null point of a chart (Bug #83089) and the '' and the null
 * bound of a composite range slider (Bug #82974) are separate values, so each selects its own
 * rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  SelectionNullBlankConditionTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionNullBlankConditionTest {
   private static final String DB = "memory:bug82639";
   /** The SQL text of each query sent to the database, before VarSQL. */
   private static final List<String> SENT = Collections.synchronizedList(new ArrayList<>());
   private static final String[] COLUMNS = { "id", "v", "grp" };
   private static final String[] TYPES = { XSchema.INTEGER, XSchema.STRING, XSchema.STRING };
   /** id, v, grp. No whitespace-only value: '  ' = '' is true on Derby (pad space). */
   private static final Object[][] ROWS = {
      { 1, "abc", "A" },
      { 6, "", "A" },
      { 7, "", "B" },
      { 10, "null", "A" },
      { 12, null, "A" },
      { 13, null, "B" } };

   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster, eventPublisher);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         DataSource ds = derby();
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         when(factory.getConnectionPool(any(), any())).thenReturn(ds);
         return factory;
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory connectionPoolFactory) {
         return new Drivers(plugins, connectionPoolFactory);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      public XRepository xRepository() {
         return mock(XRepository.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      // runs the query's SQL on the Derby table with the real JDBCHandler
      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XDataService dataService = mock(XDataService.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);

               if(query instanceof JDBCQuery jquery) {
                  SENT.add(jquery.getSQLAsString());
               }

               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         return new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
      }
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table selnull");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         stmt.executeUpdate("create table selnull (id int, v varchar(20), grp varchar(10))");
      }

      try(Connection conn = derby().getConnection();
          PreparedStatement stmt = conn.prepareStatement("insert into selnull values (?, ?, ?)"))
      {
         for(Object[] row : ROWS) {
            stmt.setInt(1, (Integer) row[0]);
            stmt.setObject(2, row[1], Types.VARCHAR);
            stmt.setObject(3, row[2], Types.VARCHAR);
            stmt.executeUpdate();
         }
      }
   }

   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vs1");
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
   }

   // ---- selection list ----

   @Test
   void listTextNullItemSelectsTheNullText() throws Exception {
      SelectionListVSAssembly list = list(item("null"));
      List<Object> objs = list.getSelectedObjects();
      assertEquals(Collections.singletonList("null"), objs, "the text item is a value");
      assertRows(List.of(10), list.getConditionList(), "list, text 'null'");
   }

   @Test
   void listBlankItemSelectsEmptyAndNull() throws Exception {
      SelectionListVSAssembly list = list(item(null));
      assertEquals(Collections.singletonList(null), list.getSelectedObjects());
      assertRows(List.of(6, 7, 12, 13), list.getConditionList(), "list, blank");
   }

   @Test
   void listTextAndBlankItems() throws Exception {
      assertRows(List.of(6, 7, 10, 12, 13), list(item("null"), item(null)).getConditionList(),
                 "list, text 'null' + blank");
   }

   @Test
   void listValueAndBlankItems() throws Exception {
      assertRows(List.of(1, 6, 7, 12, 13), list(item("abc"), item(null)).getConditionList(),
                 "list, 'abc' + blank");
   }

   // ---- selection tree ----

   @Test
   void oneLevelTreeTextNull() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "v" }, node(0, "null"));
      assertRows(List.of(10), tree.getConditionList(), "one-level tree, text 'null'");
   }

   @Test
   void oneLevelTreeBlank() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "v" }, node(0, null));
      assertRows(List.of(6, 7, 12, 13), tree.getConditionList(), "one-level tree, blank");
   }

   @Test
   void treeLeafTextNull() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "grp", "v" },
                                          node(0, "A", node(1, "null")));
      assertRows(List.of(10), tree.getConditionList(), "tree grp/v, A/'null'");
   }

   @Test
   void treeLeafBlank() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "grp", "v" },
                                          node(0, "A", node(1, null)));
      assertRows(List.of(6, 12), tree.getConditionList(), "tree grp/v, A/blank");
   }

   /**
    * The blank parent's (IS NULL OR = '') must be kept together before "AND child": the blank
    * rows of group B (7, 13) must not come back.
    */
   @Test
   void treeBlankParentKeepsTheChildFilter() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "v", "grp" },
                                          node(0, null, node(1, "A")));
      assertRows(List.of(6, 12), tree.getConditionList(), "tree v/grp, blank/A");
   }

   @Test
   void treeTwoParents() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "v", "grp" },
                                          node(0, null, node(1, "A")),
                                          node(0, "abc", node(1, "A")));
      assertRows(List.of(1, 6, 12), tree.getConditionList(), "tree v/grp, blank/A + abc/A");
   }

   @Test
   void treeTextNullParent() throws Exception {
      SelectionTreeVSAssembly tree = tree(new String[] { "v", "grp" },
                                          node(0, "null", node(1, "A")));
      assertRows(List.of(10), tree.getConditionList(), "tree v/grp, 'null'/A");
   }

   @Test
   void idModeTreeTextNull() throws Exception {
      SelectionTreeVSAssembly tree = idTree(node(0, "null"));
      assertRows(List.of(10), tree.getConditionList(), "ID tree, text 'null'");
   }

   @Test
   void idModeTreeBlank() throws Exception {
      SelectionTreeVSAssembly tree = idTree(node(0, null));
      assertRows(List.of(6, 7, 12, 13), tree.getConditionList(), "ID tree, blank");
   }

   // ---- chart brush (bug #83089) ----

   /** Brushing the '' bar selects the '' rows only, not the NULL rows. */
   @Test
   void chartBrushOfTheBlankBarSelectsTheEmptyRows() throws Exception {
      assertRows(List.of(6, 7), brush(new VSFieldValue("v", "", true)), "chart, '' bar");
   }

   /**
    * The NULL bar selects the NULL rows only, pushed (IS NULL) and in memory ("is null" matches
    * only null, bug #82547), so the '' rows stay with the '' bar.
    */
   @Test
   void chartBrushOfTheNullBarSelectsTheNullRows() throws Exception {
      assertRows(List.of(12, 13), brush(new VSFieldValue("v", null, true)), "chart, NULL bar");
   }

   /** The same for a none-range (logical) brush, and for both bars brushed together. */
   @Test
   void chartBrushOfBlankAndNullBarsWithoutRange() throws Exception {
      assertRows(List.of(6, 7), brush(VSSelection.NONE_RANGE, new VSFieldValue("v", "", true)),
                 "chart none range, '' bar");
      assertRows(List.of(12, 13),
                 brush(VSSelection.NONE_RANGE, new VSFieldValue("v", null, true)),
                 "chart none range, NULL bar");
      assertRows(List.of(6, 7, 12, 13),
                 brush(new VSFieldValue("v", "", true), new VSFieldValue("v", null, true)),
                 "chart, '' + NULL bars");
      assertRows(List.of(6, 7, 12, 13),
                 brush(VSSelection.NONE_RANGE, new VSFieldValue("v", "", true),
                       new VSFieldValue("v", null, true)),
                 "chart none range, '' + NULL bars");
   }

   @Test
   void chartBrushOfTextBarAndBlankBar() throws Exception {
      assertRows(List.of(1, 6, 7),
                 brush(new VSFieldValue("v", "abc", true), new VSFieldValue("v", "", true)),
                 "chart, 'abc' + '' bars");
   }

   @Test
   void chartBrushOfTextNullBar() throws Exception {
      assertRows(List.of(10), brush(new VSFieldValue("v", "null", true)), "chart, text 'null' bar");
   }

   /** One point per value, on the string dimension v, as the chart brush builds the selection. */
   private static ConditionList brush(VSFieldValue... values) {
      return brush(VSSelection.PHYSICAL_RANGE, values);
   }

   private static ConditionList brush(int range, VSFieldValue... values) {
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute((ColumnRef) ref("v", XSchema.STRING));
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("v");
      dim.setDataType(XSchema.STRING);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim);
      info.update(new Viewsheet(), columns, false, null, null, null);
      ChartVSAssemblyInfo ainfo = new ChartVSAssemblyInfo();
      ainfo.setVSChartInfo(info);
      VSSelection selection = new VSSelection();
      selection.setRange(range);

      for(VSFieldValue value : values) {
         VSPoint point = new VSPoint();
         point.addValue(value);
         selection.addPoint(point);
      }

      return ainfo.getConditionList(selection, columns);
   }

   // ---- user "is null" and generated blank conditions (Bug #82547) ----

   @Test
   void userIsNullMatchesOnlyNull() throws Exception {
      assertRows(List.of(12, 13), userNull(false), "v is null");
   }

   @Test
   void userIsNotNullKeepsEmpty() throws Exception {
      assertRows(List.of(1, 6, 7, 10), userNull(true), "v is not null");
   }

   /** The blank member of a manual named group still holds the '' and the null rows. */
   @Test
   void manualNamedGroupBlankMemberMatchesEmptyAndNull() throws Exception {
      ConditionList conds =
         ExpertNamedGroupInfo.createManualCondition(ref("v", XSchema.STRING), "", 0);
      assertEquals(3, conds.getSize(), conds.toString());
      assertRows(List.of(6, 7, 12, 13), conds, "manual group, blank member");

      conds = ExpertNamedGroupInfo.createManualCondition(ref("i", XSchema.INTEGER), "", 0);
      assertEquals(1, conds.getSize(), conds.toString());
      assertCondition(conds, 0, XCondition.NULL);
   }

   /** Not blank (Others when the blank is shown) keeps the rows not null and not ''. */
   @Test
   void notBlankConditionExcludesEmptyAndNull() throws Exception {
      Condition cond = new Condition(XSchema.STRING);
      cond.setConvertingType(false);
      cond.setOperation(XCondition.NULL);
      cond.setNegated(true);
      ConditionList conds = VSUtil.createBlankCondition(ref("v", XSchema.STRING), cond);
      assertEquals(JunctionOperator.AND, conds.getJunction(1));
      assertRows(List.of(1, 10), conds, "v not blank");
   }

   /** A blank cell condition appended to an AND chain stays a group. */
   @Test
   void blankConditionInAnAndChain() throws Exception {
      Condition grp = new Condition(XSchema.STRING);
      grp.setOperation(XCondition.EQUAL_TO);
      grp.addValue("A");
      Condition blank = new Condition(XSchema.STRING);
      blank.setConvertingType(false);
      blank.setOperation(XCondition.NULL);

      ConditionList conds = new ConditionList();
      VSUtil.appendCondition(conds, VSUtil.createBlankCondition(ref("v", XSchema.STRING), blank), 0);
      conds.append(new JunctionOperator(JunctionOperator.AND, 0));
      conds.append(new ConditionItem(ref("grp", XSchema.STRING), grp, 0));
      assertRows(List.of(6, 12), conds, "(v blank) and grp = A");
   }

   /**
    * A composite range slider bound of '' is a value and a null bound is only null (Bug #82974),
    * so each selects only its own rows, pushed and in memory.
    */
   @Test
   void rangeSliderBlankAndNullBoundsSelectTheirOwnRows() throws Exception {
      DataRef v = ref("v", XSchema.STRING);

      assertRows(List.of(6, 7), slider("", "", true, v).createConditionList(), "slider ['', '']");
      assertRows(List.of(12, 13), slider(null, null, true, v).createConditionList(),
                 "slider [null, null]");
      assertRows(List.of(6, 7, 12, 13), slider(null, "", true, v).createConditionList(),
                 "slider [null, '']");
      assertRows(List.of(1), slider("", "abc", false, v).createConditionList(),
                 "slider ('', 'abc']");
      assertRows(List.of(1, 6, 7), slider(null, "abc", false, v).createConditionList(),
                 "slider (null, 'abc']");
   }

   private static RangeCondition slider(Object min, Object max, boolean lowerInclusive,
                                        DataRef ref)
      throws Exception
   {
      Constructor<RangeCondition> ctor = RangeCondition.class.getDeclaredConstructor(
         Object[].class, Object[].class, DataRef[].class, boolean.class, boolean.class,
         boolean.class, String.class);
      ctor.setAccessible(true);
      return ctor.newInstance(new Object[] { min }, new Object[] { max }, new DataRef[] { ref },
                              lowerInclusive, true, true, "s1");
   }

   private static ConditionList userNull(boolean negated) {
      AssetCondition cond = new AssetCondition(XSchema.STRING);
      cond.setOperation(XCondition.NULL);
      cond.setNegated(negated);
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(ref("v", XSchema.STRING), cond, 0));
      return conds;
   }

   // ---- condition shapes ----

   @Test
   void createConditionListDecodesStrictly() {
      ConditionList conds = VSUtil.createConditionList(ref("v", XSchema.STRING), objs("null"));
      assertEquals(1, conds.getSize());
      assertCondition(conds, 0, XCondition.EQUAL_TO, "null");

      // the public method (MV metadata) keeps a bare IS NULL: no '' item
      conds = VSUtil.createConditionList(ref("v", XSchema.STRING), objs((Object) null));
      assertEquals(1, conds.getSize());
      assertCondition(conds, 0, XCondition.NULL);

      conds = VSUtil.createConditionList(ref("v", XSchema.STRING), objs("__null__"));
      assertEquals(1, conds.getSize());
      assertCondition(conds, 0, XCondition.NULL);

      // was "= false"
      conds = VSUtil.createConditionList(ref("b", XSchema.BOOLEAN), objs("__null__"));
      assertEquals(1, conds.getSize());
      assertCondition(conds, 0, XCondition.NULL);

      // the value has the type of the column (60208)
      conds = VSUtil.createConditionList(ref("i", XSchema.INTEGER), objs("5"));
      assertEquals(1, conds.getSize());
      assertCondition(conds, 0, XCondition.EQUAL_TO, 5);
   }

   @Test
   void blankOfAStringColumnIsNullOrEmpty() {
      for(String type : new String[] { XSchema.STRING, XSchema.CHAR }) {
         ConditionList conds = VSUtil.createSelectionConditionList(ref("v", type), objs((Object) null));
         assertEquals(3, conds.getSize(), type + ": " + conds);
         assertCondition(conds, 0, XCondition.NULL);
         assertEquals(JunctionOperator.OR, conds.getJunction(1));
         assertCondition(conds, 2, XCondition.EQUAL_TO, "");

         conds = VSUtil.createSelectionCondition(ref("v", type), null);
         assertEquals(3, conds.getSize(), type + ": " + conds);
         assertCondition(conds, 0, XCondition.NULL);
         assertCondition(conds, 2, XCondition.EQUAL_TO, "");
      }

      ConditionList conds = VSUtil.createSelectionConditionList(ref("v", XSchema.STRING),
                                                                objs("null", null));
      assertEquals(5, conds.getSize(), conds.toString());
      assertCondition(conds, 0, XCondition.EQUAL_TO, "null");
      assertCondition(conds, 2, XCondition.NULL);
      assertCondition(conds, 4, XCondition.EQUAL_TO, "");
   }

   @Test
   void blankOfOtherColumnsIsNull() {
      DataRef cube = ref("v", XSchema.STRING);
      ((AttributeRef) ((ColumnRef) cube).getDataRef()).setRefType(DataRef.CUBE_DIMENSION);
      assertNotEquals(0, cube.getRefType() & DataRef.CUBE);

      for(DataRef ref : new DataRef[] { ref("i", XSchema.INTEGER), ref("d", XSchema.DATE),
                                        ref("t", XSchema.TIME), ref("b", XSchema.BOOLEAN), cube })
      {
         ConditionList conds = VSUtil.createSelectionConditionList(ref, objs((Object) null));
         assertEquals(1, conds.getSize(), ref.getDataType() + ": " + conds);
         assertCondition(conds, 0, XCondition.NULL);
      }

      ConditionList conds = VSUtil.createSelectionCondition(ref("i", XSchema.INTEGER), null);
      assertEquals(1, conds.getSize());
      assertCondition(conds, 0, XCondition.NULL);
   }

   private static void assertCondition(ConditionList conds, int index, int op, Object... values) {
      XCondition cond = conds.getXCondition(index);
      assertEquals(op, cond.getOperation(), "operation of item " + index + " in " + conds);

      if(op != XCondition.NULL) {
         assertEquals(Arrays.asList(values), ((Condition) cond).getValues(),
                      "values of item " + index + " in " + conds);
      }
   }

   private static List<Object> objs(Object... vals) {
      return new ArrayList<>(Arrays.asList(vals));
   }

   // ---- assemblies ----

   private static SelectionValue item(String value) {
      SelectionValue sval = new SelectionValue(value == null ? "" : value, value);
      sval.setState(SelectionValue.STATE_SELECTED);
      return sval;
   }

   private static CompositeSelectionValue node(int level, String value,
                                               CompositeSelectionValue... children)
   {
      CompositeSelectionValue cval = new CompositeSelectionValue(value == null ? "" : value, value);
      cval.setLevel(level);
      cval.setState(SelectionValue.STATE_SELECTED);
      SelectionList slist = new SelectionList();

      for(CompositeSelectionValue child : children) {
         slist.addSelectionValue(child);
      }

      cval.setSelectionList(slist);
      return cval;
   }

   private SelectionListVSAssembly list(SelectionValue... items) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet, "List" + (++count));
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      info.setTableName("T1");
      info.setDataRef(ref("v", XSchema.STRING));
      viewsheet.addAssembly(list);
      SelectionList slist = new SelectionList();
      slist.setSelectionValues(items);
      list.setStateSelectionList(slist);
      return list;
   }

   private SelectionTreeVSAssembly tree(String[] columns, CompositeSelectionValue... nodes) {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      tree.setTableName("T1");
      DataRef[] refs = new DataRef[columns.length];

      for(int i = 0; i < columns.length; i++) {
         refs[i] = ref(columns[i], XSchema.STRING);
      }

      tree.setDataRefs(refs);
      viewsheet.addAssembly(tree);
      tree.setStateCompositeSelectionValue(root(nodes));
      return tree;
   }

   /** A tree in ID mode (parent/child id columns) whose id column is v. */
   private SelectionTreeVSAssembly idTree(CompositeSelectionValue... nodes) {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      tree.setTableName("T1");
      tree.setMode(SelectionTreeVSAssemblyInfo.ID);
      tree.setIDValue("v");
      tree.setParentIDValue("grp");
      tree.setLabelValue("v");
      tree.setDataRefs(new DataRef[] { ref("grp", XSchema.STRING), ref("v", XSchema.STRING) });
      viewsheet.addAssembly(tree);
      assertTrue(tree.isIDMode());
      tree.setStateCompositeSelectionValue(root(nodes));
      return tree;
   }

   private static CompositeSelectionValue root(CompositeSelectionValue... nodes) {
      CompositeSelectionValue root = new CompositeSelectionValue();
      root.setLevel(-1);
      SelectionList slist = new SelectionList();

      for(CompositeSelectionValue node : nodes) {
         slist.addSelectionValue(node);
      }

      root.setSelectionList(slist);
      return root;
   }

   private static DataRef ref(String column, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
      ref.setDataType(type);
      return ref;
   }

   // ---- running the condition ----

   /** The condition must give the expected rows both pushed into the SQL and in memory. */
   private void assertRows(List<Integer> expected, ConditionList conds, String label)
      throws Exception
   {
      assertNotNull(conds, label + ": no condition");
      assertEquals(expected, pushedIds(conds.clone()),
                   label + ", pushed; condition " + conds + "; sql " + lastSql());
      assertEquals(expected, memoryIds(conds.clone()), label + ", in memory; condition " + conds);
   }

   private static String lastSql() {
      return SENT.isEmpty() ? "-" : SENT.get(SENT.size() - 1);
   }

   private List<Integer> pushedIds(ConditionList conds) throws Exception {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws);
      table.setPreRuntimeConditionList(conds);
      List<Integer> ids = ids(ws);
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      return ids;
   }

   private List<Integer> memoryIds(ConditionList conds) throws Exception {
      AssetDataCache.getCache().clearCache();
      Worksheet ws = new Worksheet();
      Object[][] data = new Object[ROWS.length + 1][];
      data[0] = COLUMNS;
      System.arraycopy(ROWS, 0, data, 1, ROWS.length);
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "T1");
      table.setEmbeddedData(new XEmbeddedTable(TYPES, data));
      ws.addAssembly(table);
      table.setPreRuntimeConditionList(conds);
      return ids(ws);
   }

   private static List<Integer> ids(Worksheet ws) throws Exception {
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      TableLens lens = box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      lens.moreRows(Integer.MAX_VALUE);
      assertTrue(lens.getColCount() >= 3, "query failed, placeholder lens returned");
      List<Integer> ids = new ArrayList<>();

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         ids.add(((Number) lens.getObject(r, 0)).intValue());
      }

      Collections.sort(ids);
      return ids;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select selnull.id, selnull.v, selnull.grp from selnull";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82639");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);

      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));

      ColumnSelection columns = new ColumnSelection();

      for(int i = 0; i < COLUMNS.length; i++) {
         AttributeRef aref = new AttributeRef(COLUMNS[i]);
         aref.setSqlType(i == 0 ? Types.INTEGER : Types.VARCHAR);
         ColumnRef ref = new ColumnRef(aref);
         ref.setDataType(TYPES[i]);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   private Viewsheet viewsheet;
   private int count;
}
