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
package inetsoft.uql.asset.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.*;
import inetsoft.report.internal.binding.AssetNamedGroupInfo;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85976: renaming a source of a dashboard must rename it in the dashboard's bookmarks too.
 * Otherwise the restore skips the state of charts and crosstabs, and puts a freehand table, a
 * selection in a container and the calculated fields back on a source that no longer exists.
 * <p>
 * Every test stores real sheets and bookmarks, runs the real transform and restores the bookmark
 * with {@link VSBookmark#getBookmark}. The state in the dashboard is Sum, in the bookmark Max.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  VSBookmarkRenameTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSBookmarkRenameTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final IdentityID ALICE = new IdentityID("alice", ORG);
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final IdentityID CAROL = new IdentityID("carol", ORG);
   private static final String CUBE = Assembly.CUBE_VS + "cubes/Cube1";
   private static int serial = 0;

   @TempDir
   Path tempDir;

   private AssetRepository repository;
   private int id;

   @BeforeEach
   void setUp() {
      repository = AssetUtil.getAssetRepository(false);
      id = ++serial;
   }

   @Test
   void tableRename() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      Viewsheet vs = allAssemblies(ws, table("Sales"), "amount");
      addChart(vs, "ChartOther", table("Other"), "amount");
      addContainer(vs, "Box2", "qty", "Other", "Sales");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Revenue");

      assertStates(allStates("null.Revenue", "amount", "ChartOther", "null.Other Max(amount)",
                             "Box2_list", "[Other, Revenue] qty"),
                   restore(entry, ALICE, "b"));
   }

   @Test
   void tableAndColumnRename() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      Viewsheet vs = allAssemblies(ws, table("Sales"), "amount");
      addChart(vs, "ChartOther", table("Other"), "amount");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Revenue", "Revenue.amount", "money");

      assertStates(allStates("null.Revenue", "money", "ChartOther", "null.Other Max(amount)"),
                   restore(entry, ALICE, "b"));
   }

   static Stream<OutputVSAssembly> outputs() {
      return Stream.of(new GaugeVSAssembly(), new TextVSAssembly(), new ImageVSAssembly(),
                       new CylinderVSAssembly(), new ThermometerVSAssembly(),
                       new SlidingScaleVSAssembly());
   }

   @ParameterizedTest
   @MethodSource("outputs")
   void columnRenameInOutput(OutputVSAssembly output) throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      Viewsheet vs = new Viewsheet(ws);
      output = (OutputVSAssembly) output.getClass().getConstructor(Viewsheet.class, String.class)
         .newInstance(vs, "Output1");
      addOutput(vs, output, "Sales", "amount");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales.amount", "money");

      Viewsheet restored = restore(entry, ALICE, "b");
      assertStates(Map.of("Output1", "[money]"), restored);
      assertEquals("money", ((OutputVSAssembly) restored.getAssembly("Output1"))
         .getScalarBindingInfo().getColumnValue());
   }

   // a source with a prefix is not made by the composer, but the dashboard rename supports it
   @Test
   void tableWithPrefixRename() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = viewsheet("vs", allAssemblies(
         ws, new SourceInfo(SourceInfo.ASSET, "P", "Sales"), "amount"));
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Revenue", "Revenue.amount", "money");

      assertStates(allStates("P.Revenue", "money"), restore(entry, ALICE, "b"));
   }

   // the other table has a column of the same name
   @Test
   void columnRename() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      Viewsheet vs = allAssemblies(ws, table("Sales"), "amount");
      addChart(vs, "ChartOther", table("Other"), "amount");
      addGauge(vs, "Gauge1", "Sales", "amount");
      addGauge(vs, "GaugeOther", "Other", "amount");
      addContainer(vs, "Box2", "amount", "Other");
      addCalcField(vs, "Other", "CFOther", "field['amount']*3");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales.amount", "money");

      assertStates(allStates("null.Sales", "money", "ChartOther", "null.Other Max(amount)",
                             "Gauge1", "[money]", "GaugeOther", "[amount]",
                             "Box2_list", "[Other] amount",
                             "CFOther", "Other field['amount']*3"),
                   restore(entry, ALICE, "b"));
   }

   enum ModelRename {
      MODEL("Model", "Model2", RenameInfo.SOURCE, "F/ds.Model2", "Cust:amount"),
      DATA_SOURCE("F/ds", "F/ds2", RenameInfo.DATA_SOURCE, "F/ds2.Model", "Cust:amount"),
      FOLDER("F/ds", "G/ds", RenameInfo.DATA_SOURCE_FOLDER, "G/ds.Model", "Cust:amount"),
      ENTITY("Cust", "Client", RenameInfo.TABLE, "F/ds.Model", "Client:amount"),
      ATTRIBUTE("Cust.amount", "Cust.money", RenameInfo.COLUMN, "F/ds.Model", "Cust:money");

      ModelRename(String oname, String nname, int type, String source, String column) {
         this.oname = oname;
         this.nname = nname;
         this.type = type;
         this.source = source;
         this.column = column;
      }

      // the shapes that XDataModel, DependencyTransformer and LogicalModelService create
      RenameInfo create() {
         RenameInfo info = new RenameInfo(oname, nname, RenameInfo.LOGIC_MODEL | type);

         if(this != MODEL) {
            info.setSource("Model");
         }

         if(this == ENTITY || this == ATTRIBUTE) {
            info.setTable(this == ENTITY ? nname : "Cust");
            info.setOldEntity("Cust");
         }

         if(this != DATA_SOURCE && this != FOLDER) {
            info.setPrefix("F/ds");
         }

         return info;
      }

      final String oname;
      final String nname;
      final int type;
      final String source;
      final String column;
   }

   // the composer, the wizard and scripts bind to a model without its data source
   enum ModelBinding {
      NO_PREFIX(SourceInfo.ASSET, null), PREFIX(SourceInfo.MODEL, "F/ds");

      ModelBinding(int type, String prefix) {
         this.type = type;
         this.prefix = prefix;
      }

      SourceInfo create() {
         return new SourceInfo(type, prefix, "Model");
      }

      // the expected source, given the one with the prefix
      String getSource(String source) {
         return prefix == null ? "null" + source.substring(source.indexOf('.')) : source;
      }

      final int type;
      final String prefix;
   }

   static Stream<Arguments> modelRenames() {
      return Arrays.stream(ModelBinding.values()).flatMap(
         binding -> Arrays.stream(ModelRename.values()).map(r -> Arguments.of(binding, r)));
   }

   @ParameterizedTest
   @MethodSource("modelRenames")
   void modelRename(ModelBinding binding, ModelRename rename) throws Exception {
      Viewsheet vs = allAssemblies(model("F/ds", "Model"), binding.create(), "Cust:amount");
      addGauge(vs, "Gauge1", "Model", "Cust:amount");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      transform(entry, rename.create());

      assertStates(allStates(binding.getSource(rename.source), rename.column,
                             "Gauge1", "[" + rename.column + "]"),
                   restore(entry, ALICE, "b"));
   }

   // a model in a folder of the data source has the folder in its path
   @Test
   void modelInFolderRename() throws Exception {
      AssetEntry base = model("F/ds", "Folder/Model");
      base.setProperty("source", "Model");
      AssetEntry entry = viewsheet(
         "vs", allAssemblies(base, ModelBinding.NO_PREFIX.create(), "Cust:amount"));
      addBookmark(entry, ALICE, "b");

      transform(entry, ModelRename.ATTRIBUTE.create());
      transform(entry, ModelRename.MODEL.create());

      assertStates(allStates("null.Model2", "Cust:money"), restore(entry, ALICE, "b"));
   }

   // another data source has a model of the same name
   @ParameterizedTest
   @EnumSource
   void modelOfOtherDataSourceNotRenamed(ModelRename rename) throws Exception {
      AssetEntry entry = viewsheet("vs", allAssemblies(
         model("G/other", "Model"), ModelBinding.NO_PREFIX.create(), "Cust:amount"));
      addBookmark(entry, ALICE, "b");
      byte[] data = getData(entry, ALICE, "b");

      transform(entry, rename.create());

      assertArrayEquals(data, getData(entry, ALICE, "b"));
   }

   // a bookmark saved before the dashboard was moved to the model of another data source
   @Test
   void stateOnModelOfOtherDataSourceNotRenamed() throws Exception {
      Viewsheet vs = new Viewsheet(model("F/ds", "Model"));
      SourceInfo other = new SourceInfo(SourceInfo.MODEL, "G/other", "Model");
      addChart(vs, "Chart1", other, "Cust:amount");
      addCalcTable(vs, "Calc1", other, "Cust:amount");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");
      byte[] data = getData(entry, ALICE, "b");

      transform(entry, ModelRename.ATTRIBUTE.create());
      transform(entry, ModelRename.MODEL.create());

      assertArrayEquals(data, getData(entry, ALICE, "b"));
   }

   // a state writes a missing prefix as "null", which is not the name of the data source
   @Test
   void dataSourceNamedNull() throws Exception {
      AssetEntry entry = viewsheet("vs", allAssemblies(
         model("null", "Model"), ModelBinding.NO_PREFIX.create(), "Cust:amount"));
      addBookmark(entry, ALICE, "b");
      RenameInfo info = new RenameInfo("null", "ds",
                                       RenameInfo.LOGIC_MODEL | RenameInfo.DATA_SOURCE);
      info.setSource("Model");

      transform(entry, info);

      assertStates(allStates("null.Model", "Cust:amount"), restore(entry, ALICE, "b"));
   }

   // a dashboard on a model that has an extended model gets a rename for each of them
   @Test
   void extendedModelDataSourceRename() throws Exception {
      SourceInfo source = new SourceInfo(SourceInfo.MODEL, "F/ds", "Model");
      AssetEntry entry = viewsheet(
         "vs", allAssemblies(model("F/ds", "Model"), source, "Cust:amount"));
      addBookmark(entry, ALICE, "b");

      RenameInfo extended = ModelRename.DATA_SOURCE.create();
      extended.setSource("Model/Extended");
      transform(entry, ModelRename.DATA_SOURCE.create(), extended);

      assertStates(allStates("F/ds2.Model", "Cust:amount"), restore(entry, ALICE, "b"));
   }

   // the worksheet passes the rename of the entity on, but its tables keep their names
   @Test
   void entityNamedAsWorksheetTable() throws Exception {
      AssetEntry wsEntry = modelWorksheet();
      AssetEntry entry = viewsheet("vs", allAssemblies(wsEntry, table("Cust"), "amount"));
      addBookmark(entry, ALICE, "b");

      // a second worksheet has a mirror of the table
      Worksheet ws2 = new Worksheet();
      MirrorTableAssembly mirror = new MirrorTableAssembly(
         ws2, "Mirror1", wsEntry, true, (TableAssembly) loadWorksheet(wsEntry).getAssembly("Cust"));
      ws2.addAssembly(mirror);
      AssetEntry ws2Entry = entry(AssetEntry.Type.WORKSHEET, "ws2");
      repository.setSheet(ws2Entry, ws2, null, true);
      depend(wsEntry, ws2Entry);
      AssetEntry entry2 = viewsheet("vs2", allAssemblies(ws2Entry, table("Mirror1"), "amount"));
      addBookmark(entry2, ALICE, "b");
      byte[] data = getData(entry, ALICE, "b");
      byte[] data2 = getData(entry2, ALICE, "b");
      Map<String, String> states = describe(load(entry));
      Map<String, String> states2 = describe(load(entry2));

      transform(wsEntry, ModelRename.ENTITY.create());

      Worksheet renamed = loadWorksheet(wsEntry);
      TableAssembly table = (TableAssembly) renamed.getAssembly("Cust");
      assertNotNull(table, "the table keeps its name");
      assertEquals("Client", table.getColumnSelection(false).getAttribute(0).getEntity());
      assertEquals(states, describe(load(entry)));
      assertArrayEquals(data, getData(entry, ALICE, "b"));

      mirror = (MirrorTableAssembly) loadWorksheet(ws2Entry).getAssembly("Mirror1");
      assertNotNull(mirror, "the mirror keeps its name");
      assertEquals(wsEntry, mirror.getEntry());
      assertEquals(states2, describe(load(entry2)));
      assertArrayEquals(data2, getData(entry2, ALICE, "b"));
   }

   // the rename that the worksheet passes on is sent to the nodes where the dashboard is open, and
   // is queued when it is saved there. It must still be known as that of an entity
   @Test
   void entityNamedAsWorksheetTableSentAndQueued() throws Exception {
      AssetEntry wsEntry = modelWorksheet();
      AssetEntry entry = viewsheet("vs", allAssemblies(wsEntry, table("Cust"), "amount"));
      addBookmark(entry, ALICE, "b");
      byte[] data = getData(entry, ALICE, "b");
      Map<String, String> states = describe(load(entry));
      RenameDependencyInfo passedOn = AssetDependencyTransformer.renameDep(
         wsEntry, null, List.of(ModelRename.ENTITY.create()), true).get(0);
      assertEquals("Cust", passedOn.getRenameInfo(entry).get(0).getOldName());

      RenameTransformFinishedEvent event = SerializationUtils.roundtrip(
         new RenameTransformFinishedEvent(entry, passedOn));
      RenameTransformQueue queue = new RenameTransformQueue();
      queue.add(event.getDependencyInfo());
      ObjectMapper mapper = new ObjectMapper();
      RenameDependencyInfo queued = mapper.readValue(
         mapper.writeValueAsString(queue), RenameTransformQueue.class).peek();
      assertTrue(DependencyTransformer.renameDep(queued, false));

      assertEquals(1, queued.getRenameInfo(entry).size());
      assertEquals(states, describe(load(entry)));
      assertArrayEquals(data, getData(entry, ALICE, "b"));
   }

   // the composer names the table as the entry of the base, without schema and data source
   @ParameterizedTest
   @CsvSource({ "7, , T1, null.T1", "2, F/ds, SA.T1, F/ds2.SA.T1" })
   void physicalTableDataSourceRename(int type, String prefix, String table, String source)
      throws Exception
   {
      AssetEntry base = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE,
                                       "F/ds/TABLE/SA/T1", null, ORG);
      base.setProperty("prefix", "F/ds");
      base.setProperty("source", "SA.T1");
      AssetEntry entry = viewsheet("vs", allAssemblies(
         base, new SourceInfo(type, prefix, table), "amount"));
      addBookmark(entry, ALICE, "b");

      RenameInfo info = new RenameInfo("F/ds", "F/ds2",
                                       RenameInfo.PHYSICAL_TABLE | RenameInfo.DATA_SOURCE);
      info.setSource("TABLE/SA/T1");
      transform(entry, info);

      Map<String, String> expected = allStates(source, "amount");
      expected.put("Box1_list", "[" + table + "] amount");
      expected.put("CF", table + " field['amount']*2");
      assertStates(expected, restore(entry, ALICE, "b"));
   }

   // a cube is bound without a prefix, its data source is part of the name
   @ParameterizedTest
   @NullSource
   @ValueSource(strings = "cubes")
   void cubeDataSourceRename(String prefix) throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = viewsheet("vs", allAssemblies(
         ws, new SourceInfo(prefix == null ? SourceInfo.ASSET : SourceInfo.CUBE, prefix, CUBE),
         "amount"));
      addBookmark(entry, ALICE, "b");

      transform(entry, new RenameInfo(Assembly.CUBE_VS + "cubes", Assembly.CUBE_VS + "olap",
                                      RenameInfo.CUBE | RenameInfo.DATA_SOURCE, false));

      assertStates(allStates(prefix + "." + Assembly.CUBE_VS + "olap/Cube1", "amount"),
                   restore(entry, ALICE, "b"));
   }

   // an old table is replaced: Sales becomes Sales_old and Sales_new becomes Sales
   @Test
   void tableTakesNameOfAnotherTable() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales_new", "Sales");
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "ChartOld", table("Sales"), "amount");
      addChart(vs, "ChartNew", table("Sales_new"), "qty");
      vs.getViewsheetInfo().setOnInit(
         "runQuery('ws:global:" + ws.getPath() + ":Sales');" +
         "runQuery2('ws:global:" + ws.getPath() + ":Sales_new');");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Sales_old", "Sales_new", "Sales");

      assertStates(Map.of("ChartOld", "null.Sales_old Sum(amount)",
                          "ChartNew", "null.Sales Sum(qty)"), load(entry));
      assertStates(Map.of("ChartOld", "null.Sales_old Max(amount)",
                          "ChartNew", "null.Sales Max(qty)"), restore(entry, ALICE, "b"));
      assertTrue(load(entry).getViewsheetInfo().getOnInit()
                    .contains("runQuery('ws:global:" + ws.getPath() + ":Sales_old')"));
   }

   // the pending rename of an open dashboard runs once more, after its save wrote the old names
   @Test
   void swappedTablesAndSecondPass() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      Viewsheet vs = allAssemblies(ws, table("Sales"), "amount");
      addChart(vs, "ChartOther", table("Other"), "qty");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");
      Viewsheet opened = load(entry);
      Map<String, String> expected =
         allStates("null.Other", "amount", "ChartOther", "null.Sales Max(qty)");

      RenameDependencyInfo dinfo =
         renameInWorksheet(ws, "Sales", "Temp", "Other", "Sales", "Temp", "Other");

      assertEquals("null.Other Sum(amount)", describe(load(entry)).get("Chart1"));
      assertEquals("null.Sales Sum(qty)", describe(load(entry)).get("ChartOther"));
      assertStates(expected, restore(entry, ALICE, "b"));

      repository.setSheet(entry, opened, null, true);
      dinfo.setRecursive(false);
      dinfo.setUpdateStorage(false);
      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      assertEquals("null.Other Sum(amount)", describe(load(entry)).get("Chart1"));
      assertEquals("null.Sales Sum(qty)", describe(load(entry)).get("ChartOther"));
      assertStates(expected, restore(entry, ALICE, "b"));
   }

   // a private dashboard on a private worksheet
   @Test
   void privateDashboard() throws Exception {
      AssetEntry ws = new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.WORKSHEET,
                                     "private_ws_" + id, ALICE, ORG);
      repository.setSheet(ws, loadWorksheet(worksheet("ws", "Sales")), null, true);
      AssetEntry entry = new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "private_vs_" + id, ALICE, ORG);
      repository.setSheet(entry, allAssemblies(ws, table("Sales"), "amount"), null, true);
      depend(ws, entry);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Revenue");

      assertStates(allStates("null.Revenue", "amount"), restore(entry, ALICE, "b"));
   }

   @Test
   void unreadableBookmarkKeptAndOthersRenamed() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = viewsheet("vs", allAssemblies(ws, table("Sales"), "amount"));

      for(IdentityID user : List.of(ALICE, BOB, CAROL)) {
         addBookmark(entry, user, "b1");
         addBookmark(entry, user, "b2");
      }

      byte[] damaged = "<assembly><broken".getBytes(StandardCharsets.UTF_8);
      setData(entry, BOB, "b1", damaged);

      renameInWorksheet(ws, "Sales", "Revenue");

      Map<String, String> expected = allStates("null.Revenue", "amount");
      assertArrayEquals(damaged, getData(entry, BOB, "b1"));
      assertStates(expected, restore(entry, BOB, "b2"));
      assertStates(expected, restore(entry, ALICE, "b1"));
      assertStates(expected, restore(entry, CAROL, "b1"));
      assertStates(expected, restore(entry, CAROL, "b2"));
   }

   @Test
   void linkedDashboardRename() throws Exception {
      String target = viewsheet("target", new Viewsheet(worksheet("ws", "Sales"))).toIdentifier();
      String other = viewsheet("other", new Viewsheet(worksheet("ws", "Sales"))).toIdentifier();
      AssetEntry entry = viewsheet("vs", links(link(target, "mine", ALICE),
                                               link(other, "mine", ALICE)));
      addBookmark(entry, BOB, "b");

      String renamed = entry(AssetEntry.Type.VIEWSHEET, "renamed").toIdentifier();
      transform(entry, new RenameInfo(target, renamed, RenameInfo.HYPERLINK));

      assertEquals(List.of(renamed + "#mine", other + "#mine"), links(restore(entry, BOB, "b")));
   }

   // another dashboard, and another user of the same dashboard, have a bookmark of that name
   @Test
   void linkedBookmarkRename() throws Exception {
      String target = viewsheet("target", new Viewsheet(worksheet("ws", "Sales"))).toIdentifier();
      String other = viewsheet("other", new Viewsheet(worksheet("ws", "Sales"))).toIdentifier();
      AssetEntry entry = viewsheet("vs", links(link(target, "mine", ALICE),
                                               link(other, "mine", ALICE),
                                               link(target, "mine", BOB)));
      addBookmark(entry, BOB, "b");

      RenameInfo info = new RenameInfo("mine", "yours", RenameInfo.BOOKMARK);
      info.setBookmarkVS(target);
      info.setBookmarkUser(ALICE);
      transform(entry, info);

      List<String> expected = List.of(target + "#yours", other + "#mine", target + "#mine");
      assertEquals(expected, links(load(entry)));
      assertEquals(expected, links(restore(entry, BOB, "b")));
   }

   @Test
   void scriptFunctionRename() throws Exception {
      Viewsheet vs = new Viewsheet(worksheet("ws", "Sales"));
      addCalcTable(vs, "Calc1", table("Sales"), "amount");
      CalcTableVSAssembly calc = (CalcTableVSAssembly) vs.getAssembly("Calc1");
      calc.getTableLayout().setCellBinding(
         0, 0, new TableCellBinding(CellBinding.BIND_FORMULA, "myFn(1)"));
      calc.getVSAssemblyInfo().setScript("var x = myFn(2);");
      addCalcField(vs, "Sales", "CF", "myFn(field['amount'])");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      transform(entry, new RenameInfo("myFn", "yourFn", RenameInfo.SCRIPT_FUNCTION));

      for(Viewsheet result : List.of(load(entry), restore(entry, ALICE, "b"))) {
         calc = (CalcTableVSAssembly) result.getAssembly("Calc1");
         assertEquals("yourFn(1)", calc.getTableLayout().getCellBinding(0, 0).getValue());
         assertEquals("Sales yourFn(field['amount'])", describe(result).get("CF"));
         assertEquals("var x = yourFn(2);", calc.getVSAssemblyInfo().getScript());
      }
   }

   // the group is in another worksheet than the base
   @Test
   void namedGroupRename() throws Exception {
      Worksheet groups = new Worksheet();
      DefaultNamedGroupAssembly group = new DefaultNamedGroupAssembly(groups, "Regions");
      NamedGroupInfo groupInfo = new NamedGroupInfo();
      AssetCondition condition = new AssetCondition();
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue("E");
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(new AttributeRef(null, "region"), condition, 0));
      groupInfo.setGroupCondition("East", conditions);
      group.setNamedGroupInfo(groupInfo);
      group.setAttachedType(AttachedAssembly.DATA_TYPE_ATTACHED);
      group.setAttachedDataType(XSchema.STRING);
      groups.addAssembly(group);
      AssetEntry groupEntry = entry(AssetEntry.Type.WORKSHEET, "groups");
      repository.setSheet(groupEntry, groups, null, true);

      Viewsheet vs = new Viewsheet(worksheet("ws", "Sales"));
      addCalcTable(vs, "Calc1", table("Sales"), "amount");
      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "region");
      cell.setBType(CellBinding.GROUP);
      cell.getOrderInfo(true).setNamedGroupInfo(new AssetNamedGroupInfo(groupEntry, group));
      ((CalcTableVSAssembly) vs.getAssembly("Calc1")).getTableLayout().setCellBinding(1, 0, cell);
      AssetEntry entry = viewsheet("vs", vs);
      depend(groupEntry, entry);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(groupEntry, "Regions", "Areas");

      cell = (TableCellBinding) ((CalcTableVSAssembly) restore(entry, ALICE, "b")
         .getAssembly("Calc1")).getTableLayout().getCellBinding(1, 0);
      assertEquals("Areas", ((AssetNamedGroupInfo) cell.getOrderInfo(false).getNamedGroupInfo())
         .getName());
   }

   // the embedded dashboard is a dependent too, and may be transformed before or after the host
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void embeddedDashboardOnSameWorksheet(boolean embeddedFirst) throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry host = host(ws, ws);
      AssetEntry embedded = entry(AssetEntry.Type.VIEWSHEET, "embedded");
      addBookmark(host, ALICE, "b");
      RenameInfo[] renames = {
         tableRename(ws, "Sales", "Revenue"),
         new RenameInfo("amount", "money", RenameInfo.ASSET | RenameInfo.COLUMN,
                        ws.toIdentifier(), "Revenue") };

      for(AssetEntry entry : embeddedFirst ? List.of(embedded, host) : List.of(host, embedded)) {
         transform(entry, renames);
      }

      Map<String, String> expected = new TreeMap<>();
      allStates("null.Revenue", "money", "Gauge1", "[money]")
         .forEach((name, state) -> expected.put("VS1." + name, state));
      expected.put("Chart1", "null.Revenue Max(money)");
      assertStates(expected, restore(host, ALICE, "b"));
   }

   @Test
   void dashboardEmbeddedInEmbeddedDashboard() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry middle = host(ws, ws);
      Viewsheet vs = new Viewsheet(ws);
      embed(vs, middle);
      AssetEntry outer = viewsheet("outer", vs);
      addBookmark(outer, ALICE, "b");

      for(AssetEntry entry : List.of(outer, middle, entry(AssetEntry.Type.VIEWSHEET, "embedded"))) {
         transform(entry, tableRename(ws, "Sales", "Revenue"));
      }

      Map<String, String> restored = describe(restore(outer, ALICE, "b"));
      assertEquals("null.Revenue Max(amount)", restored.get("VS1.Chart1"));
      assertEquals("null.Revenue Max(amount)", restored.get("VS1.VS1.Chart1"));
      assertEquals("[Revenue] amount", restored.get("VS1.VS1.Box1_list"));
   }

   @Test
   void embeddedDashboardOnOtherWorksheet() throws Exception {
      AssetEntry hostWs = worksheet("ws1", "Sales");
      AssetEntry embeddedWs = worksheet("ws2", "Sales");
      AssetEntry host = host(hostWs, embeddedWs);
      addBookmark(host, ALICE, "b");

      renameInWorksheet(hostWs, "Sales", "Revenue", "Revenue.amount", "money");

      Map<String, String> restored = describe(restore(host, ALICE, "b"));
      assertEquals("null.Revenue Max(money)", restored.get("Chart1"));
      assertEquals("null.Sales Max(amount)", restored.get("VS1.Chart1"));
      assertEquals("null.Sales amount", restored.get("VS1.Calc1"));
      assertEquals("[Sales] amount", restored.get("VS1.Box1_list"));
      assertEquals("[amount]", restored.get("VS1.Gauge1"));
      assertEquals("Sales field['amount']*2", restored.get("VS1.CF"));
   }

   // the embedded dashboard still has the old names, "Other" is not the table with the column
   @Test
   void embeddedDashboardOnSwappedTables() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      Viewsheet inner = new Viewsheet(ws);
      addChart(inner, "Chart1", table("Sales"), "amount");
      addGauge(inner, "GaugeOther", "Other", "amount");
      Viewsheet vs = new Viewsheet(ws);
      embed(vs, viewsheet("embedded", inner));
      AssetEntry host = viewsheet("host", vs);
      addBookmark(host, ALICE, "b");

      transform(host, tableRename(ws, "Sales", "Other"), tableRename(ws, "Other", "Sales"),
                new RenameInfo("amount", "money", RenameInfo.ASSET | RenameInfo.COLUMN,
                               ws.toIdentifier(), "Other"));

      assertTrue(new String(getData(host, ALICE, "b"), StandardCharsets.UTF_8)
                    .contains("null.Other"));
      assertEquals("[amount]", describe(restore(host, ALICE, "b")).get("VS1.GaugeOther"));
   }

   // the model has the name of a table of the embedded dashboard's worksheet
   @Test
   void embeddedDashboardWithTableNamedAsModel() throws Exception {
      AssetEntry embeddedWs = worksheet("ws", "Model");
      AssetEntry embedded = viewsheet(
         "embedded", allAssemblies(embeddedWs, table("Model"), "Cust:amount"));
      Viewsheet vs = allAssemblies(model("F/ds", "Model"),
                                   new SourceInfo(SourceInfo.MODEL, "F/ds", "Model"), "Cust:amount");
      embed(vs, embedded);
      AssetEntry host = viewsheet("host", vs);
      addBookmark(host, ALICE, "b");

      transform(host, ModelRename.ENTITY.create());
      transform(host, ModelRename.MODEL.create());

      Map<String, String> restored = describe(restore(host, ALICE, "b"));
      assertEquals("F/ds.Model2 Max(Client:amount)", restored.get("Chart1"));
      assertEquals("null.Model Max(Cust:amount)", restored.get("VS1.Chart1"));
      assertEquals("null.Model Cust:amount", restored.get("VS1.Calc1"));
      assertEquals("[Model] Cust:amount", restored.get("VS1.Box1_list"));
      assertEquals("Model field['Cust:amount']*2", restored.get("VS1.CF"));
   }

   // a dashboard also depends on a worksheet that only its script reads
   @Test
   void renameInWorksheetThatIsNotTheBase() throws Exception {
      AssetEntry base = worksheet("base", "Sales");
      AssetEntry read = worksheet("read", "Sales");
      AssetEntry entry = viewsheet("vs", allAssemblies(base, table("Sales"), "amount"));
      depend(read, entry);
      addBookmark(entry, ALICE, "b");
      byte[] data = getData(entry, ALICE, "b");

      renameInWorksheet(read, "Sales", "Revenue", "Revenue.amount", "money");

      assertArrayEquals(data, getData(entry, ALICE, "b"));
   }

   // the source and its prefix are written in one text, "null.Sales" for the table Sales
   @Test
   void tableNamesWithDots() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "null.Sales", "a.b", "b");
      Viewsheet vs = new Viewsheet(ws);

      for(String table : new String[] { "Sales", "null.Sales", "a.b", "b" }) {
         addChart(vs, "Chart_" + table.replace('.', '_'), table(table), "amount");
      }

      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Revenue", "b", "c");

      assertStates(Map.of("Chart_Sales", "null.Revenue Max(amount)",
                          "Chart_null_Sales", "null.null.Sales Max(amount)",
                          "Chart_a_b", "null.a.b Max(amount)",
                          "Chart_b", "null.c Max(amount)"), restore(entry, ALICE, "b"));

      renameInWorksheet(ws, "null.Sales", "x.y");

      assertStates(Map.of("Chart_Sales", "null.Revenue Max(amount)",
                          "Chart_null_Sales", "null.x.y Max(amount)",
                          "Chart_a_b", "null.a.b Max(amount)",
                          "Chart_b", "null.c Max(amount)"), restore(entry, ALICE, "b"));
   }

   @Test
   void importFileDoesNotTouchStoredBookmark() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      Viewsheet vs = allAssemblies(ws, table("Sales"), "amount");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE, "b");
      byte[] data = getData(entry, ALICE, "b");
      Path file = tempDir.resolve("viewsheet.xml");

      try(PrintWriter writer = new PrintWriter(file.toFile(), StandardCharsets.UTF_8)) {
         writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
         writer.println("<root>");
         vs.writeXML(writer);
         writer.println("</root>");
      }

      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      dinfo.addRenameInfo(entry, tableRename(ws, "Sales", "Revenue"));
      dinfo.setAssetFile(entry, file.toFile());
      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      assertTrue(Files.readString(file).contains("Revenue"));
      assertArrayEquals(data, getData(entry, ALICE, "b"));
   }

   @Test
   void otherOrganizationNotTouched() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = viewsheet("vs", allAssemblies(ws, table("Sales"), "amount"));
      addBookmark(entry, ALICE, "b");
      AssetEntry otherEntry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, entry.getPath(), null, "org2");
      // the user's organization exists, bookmarks of a missing one are skipped anyway
      VSBookmark other = repository.getVSBookmark(otherEntry, new XPrincipal(ALICE), true);
      other.addBookmark("b", load(entry), VSBookmarkInfo.PRIVATE, false, true);
      repository.setVSBookmark(otherEntry, other, new XPrincipal(ALICE));
      byte[] data = getData(otherEntry, ALICE, "b");

      renameInWorksheet(ws, "Sales", "Revenue");

      assertStates(allStates("null.Revenue", "amount"), restore(entry, ALICE, "b"));
      assertTrue(new String(data, StandardCharsets.UTF_8).contains("null.Sales"));
      assertArrayEquals(data, getData(otherEntry, ALICE, "b"));
   }

   @Test
   void unchangedBookmarkNotWritten() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      AssetEntry entry = viewsheet("vs", allAssemblies(ws, table("Sales"), "amount"));
      addBookmark(entry, ALICE, "b");
      // not the text the transform would write for it
      byte[] data = ("<!-- as saved -->" + new String(
         getData(entry, ALICE, "b"), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
      setData(entry, ALICE, "b", data);
      AssetRepository spy = spy(repository);
      AssetUtil.setAssetRepository(false, spy);

      try {
         renameInWorksheet(ws, "Other", "Another");
         verify(spy).getBookmarkUsers(entry);
         verify(spy, never()).setVSBookmark(any(), any(), any());
      }
      finally {
         AssetUtil.setAssetRepository(false, repository);
      }

      assertArrayEquals(data, getData(entry, ALICE, "b"));
   }

   // a storage failure of one user is reported and does not stop the next user
   @Test
   void storageFailureReported() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = viewsheet("vs", allAssemblies(ws, table("Sales"), "amount"));
      addBookmark(entry, ALICE, "b");
      addBookmark(entry, BOB, "b");
      AssetRepository spy = spy(repository);
      doThrow(new RuntimeException("storage")).when(spy).getVSBookmark(
         any(), argThat(user -> user != null && ALICE.convertToKey().equals(user.getName())),
         anyBoolean());
      AssetUtil.setAssetRepository(false, spy);

      try {
         RenameDependencyInfo dinfo = new RenameDependencyInfo();
         dinfo.addRenameInfo(entry, tableRename(ws, "Sales", "Revenue"));
         assertFalse(DependencyTransformer.renameDep(dinfo, false));
      }
      finally {
         AssetUtil.setAssetRepository(false, repository);
      }

      assertStates(allStates("null.Revenue", "amount"), restore(entry, BOB, "b"));
   }

   private AssetEntry entry(AssetEntry.Type type, String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, name + "_85976_" + id, null, ORG);
   }

   private AssetEntry worksheet(String name, String... tables) throws Exception {
      Worksheet ws = new Worksheet();

      for(String table : tables) {
         EmbeddedTableAssembly assembly = new EmbeddedTableAssembly(ws, table);
         assembly.setEmbeddedData(new XEmbeddedTable(
            new String[] { XSchema.STRING, XSchema.INTEGER, XSchema.INTEGER },
            new Object[][] { { "region", "amount", "qty" }, { "E", 1, 2 }, { "W", 7, 8 } }));
         ws.addAssembly(assembly);
      }

      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, name);
      repository.setSheet(entry, ws, null, true);
      return entry;
   }

   private static AssetEntry model(String prefix, String model) {
      AssetEntry base = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
                                       prefix + "/" + model, null, ORG);
      base.setProperty("prefix", prefix);
      base.setProperty("source", model);
      base.setProperty("type", SourceInfo.MODEL + "");
      return base;
   }

   private AssetEntry viewsheet(String name, Viewsheet vs) throws Exception {
      AssetEntry entry = entry(AssetEntry.Type.VIEWSHEET, name);
      repository.setSheet(entry, vs, null, true);

      if(vs.getBaseEntry().isWorksheet()) {
         depend(vs.getBaseEntry(), entry);
      }

      return entry;
   }

   private static void depend(AssetEntry source, AssetEntry dependent) throws Exception {
      DependencyStorageService service = DependencyStorageService.getInstance();
      List<AssetObject> dependents =
         new ArrayList<>(DependencyTool.getDependencies(source.toIdentifier()));
      dependents.add(dependent);
      DependenciesInfo info = new DependenciesInfo();
      info.setDependencies(dependents);
      service.put(source.toIdentifier(), info);
   }

   private static SourceInfo table(String table) {
      return new SourceInfo(SourceInfo.ASSET, null, table);
   }

   // every assembly type whose state names its source
   private static Viewsheet allAssemblies(AssetEntry base, SourceInfo source, String measure) {
      Viewsheet vs = new Viewsheet(base);
      addChart(vs, "Chart1", source, measure);

      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      crosstab.setSourceInfo(source);
      VSCrosstabInfo info = new VSCrosstabInfo();
      VSDimensionRef dimension = new VSDimensionRef();
      dimension.setGroupColumnValue("region");
      info.setDesignRowHeaders(new DataRef[] { dimension });
      info.setDesignAggregates(new DataRef[] { sum(new VSAggregateRef(), measure) });
      crosstab.setVSCrosstabInfo(info);
      vs.addAssembly(crosstab);

      addCalcTable(vs, "Calc1", source, measure);

      addContainer(vs, "Box1", measure, source.getSource());
      addCalcField(vs, source.getSource(), "CF", "field['" + measure + "']*2");
      return vs;
   }

   // a selection container with one selection list, which may be on several tables
   private static void addContainer(Viewsheet vs, String name, String measure, String... tables) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, name + "_list");
      list.setTableNames(Arrays.asList(tables));
      list.setDataRef(new ColumnRef(new AttributeRef(null, "region")));
      ((SelectionListVSAssemblyInfo) list.getVSAssemblyInfo()).setMeasureValue(measure);
      vs.addAssembly(list);
      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, name);
      vs.addAssembly(container);
      container.setAssemblies(new String[] { name + "_list" });
   }

   private static void addChart(Viewsheet vs, String name, SourceInfo source, String measure) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo(source);
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      VSChartDimensionRef dimension = new VSChartDimensionRef();
      dimension.setGroupColumnValue("region");
      info.addXField(dimension);
      info.addYField((VSChartAggregateRef) sum(new VSChartAggregateRef(), measure));
      chart.setVSChartInfo(info);
      vs.addAssembly(chart);
   }

   private static void addCalcTable(Viewsheet vs, String name, SourceInfo source, String measure) {
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, name);
      calc.setSourceInfo(source);
      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, measure);
      cell.setBType(CellBinding.SUMMARY);
      cell.setFormula("Sum");
      calc.getTableLayout().setCellBinding(1, 1, cell);
      vs.addAssembly(calc);
   }

   private static void addGauge(Viewsheet vs, String name, String table, String column) {
      addOutput(vs, new GaugeVSAssembly(vs, name), table, column);
   }

   // the state of an output has its conditions but not its table
   private static void addOutput(Viewsheet vs, OutputVSAssembly gauge, String table,
                                 String column)
   {
      gauge.setScalarBindingInfo(new ScalarBindingInfo());
      gauge.getScalarBindingInfo().setTableName(table);
      gauge.getScalarBindingInfo().setColumnValue(column);
      AssetCondition condition = new AssetCondition();
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue("1");
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(
         new ColumnRef(new AttributeRef(null, column)), condition, 0));
      gauge.setPreConditionList(conditions);
      vs.addAssembly(gauge);
   }

   private static void addCalcField(Viewsheet vs, String table, String name, String expression) {
      ExpressionRef ref = new ExpressionRef(null, name);
      ref.setExpression(expression);
      CalculateRef calc = new CalculateRef();
      calc.setDataRef(ref);
      calc.setName(name);
      vs.addCalcField(table, calc);
   }

   private static VSAggregateRef sum(VSAggregateRef aggregate, String measure) {
      aggregate.setColumnValue(measure);
      aggregate.setFormulaValue("Sum");
      return aggregate;
   }

   private AssetEntry host(AssetEntry hostWs, AssetEntry embeddedWs) throws Exception {
      Viewsheet inner = allAssemblies(embeddedWs, table("Sales"), "amount");
      addGauge(inner, "Gauge1", "Sales", "amount");
      AssetEntry embedded = viewsheet("embedded", inner);
      Viewsheet vs = new Viewsheet(hostWs);
      addChart(vs, "Chart1", table("Sales"), "amount");
      embed(vs, embedded);
      return viewsheet("host", vs);
   }

   private void embed(Viewsheet host, AssetEntry entry) throws Exception {
      Viewsheet embedded = load(entry).createVSAssembly("VS1");
      embedded.setEntry(entry);
      host.addAssembly(embedded);
   }

   private Hyperlink link(String target, String bookmark, IdentityID user) {
      Hyperlink link = new Hyperlink(target, Hyperlink.VIEWSHEET_LINK);
      link.setBookmarkName(bookmark);
      link.setBookmarkUser(user.convertToKey());
      return link;
   }

   private Viewsheet links(Hyperlink... links) throws Exception {
      Viewsheet vs = new Viewsheet(worksheet("ws", "Sales"));

      for(int i = 0; i < links.length; i++) {
         addChart(vs, "Chart" + i, table("Sales"), "amount");
         getMeasure(vs, "Chart" + i).setHyperlink(links[i]);
      }

      return vs;
   }

   private static List<String> links(Viewsheet vs) {
      List<String> links = new ArrayList<>();

      for(int i = 0; vs.getAssembly("Chart" + i) != null; i++) {
         Hyperlink link = getMeasure(vs, "Chart" + i).getHyperlink();
         links.add(link.getLink() + "#" + link.getBookmarkName());
      }

      return links;
   }

   private static VSChartAggregateRef getMeasure(Viewsheet vs, String chart) {
      return (VSChartAggregateRef)
         ((ChartVSAssembly) vs.getAssembly(chart)).getVSChartInfo().getYField(0);
   }

   private Viewsheet load(AssetEntry entry) throws Exception {
      repository.clearCache(entry);
      return (Viewsheet)
         ((Viewsheet) repository.getSheet(entry, null, false, AssetContent.ALL)).clone();
   }

   // a worksheet with a table on a model, named as the entity of its columns
   private AssetEntry modelWorksheet() throws Exception {
      Worksheet ws = new Worksheet();
      BoundTableAssembly bound = new BoundTableAssembly(ws, "Cust");
      bound.setSourceInfo(new SourceInfo(SourceInfo.MODEL, "F/ds", "Model"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef("Cust", "region")));
      columns.addAttribute(new ColumnRef(new AttributeRef("Cust", "amount")));
      bound.setColumnSelection(columns, false);
      ws.addAssembly(bound);
      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, "ws");
      repository.setSheet(entry, ws, null, true);
      return entry;
   }

   private Worksheet loadWorksheet(AssetEntry entry) throws Exception {
      repository.clearCache(entry);
      return (Worksheet)
         ((Worksheet) repository.getSheet(entry, null, false, AssetContent.ALL)).clone();
   }

   // save a bookmark of the dashboard with Max instead of Sum
   private void addBookmark(AssetEntry entry, IdentityID user, String name) throws Exception {
      Viewsheet vs = load(entry);
      setMax(vs);
      VSBookmark bookmarks = repository.getVSBookmark(entry, new XPrincipal(user), true);
      bookmarks.addBookmark(name, vs, VSBookmarkInfo.PRIVATE, false, true);
      repository.setVSBookmark(entry, bookmarks, new XPrincipal(user));
   }

   private static void setMax(Viewsheet vs) {
      for(Assembly assembly : vs.getAssemblies()) {
         if(assembly instanceof ChartVSAssembly chart) {
            ((VSAggregateRef) chart.getVSChartInfo().getYField(0)).setFormulaValue("Max");
         }
         else if(assembly instanceof CrosstabVSAssembly crosstab) {
            ((VSAggregateRef) crosstab.getVSCrosstabInfo().getDesignAggregates()[0])
               .setFormulaValue("Max");
         }
         else if(assembly instanceof Viewsheet embedded) {
            setMax(embedded);
         }
      }
   }

   private Viewsheet restore(AssetEntry entry, IdentityID user, String name) throws Exception {
      return repository.getVSBookmark(entry, new XPrincipal(user), true)
         .getBookmark(name, load(entry));
   }

   private byte[] getData(AssetEntry entry, IdentityID user, String name) throws Exception {
      return (byte[]) repository.getVSBookmark(entry, new XPrincipal(user), true)
         .getBookmarkData(name);
   }

   private void setData(AssetEntry entry, IdentityID user, String name, byte[] data)
      throws Exception
   {
      VSBookmark bookmarks = repository.getVSBookmark(entry, new XPrincipal(user), true);
      bookmarks.setBookmarkData(name, data);
      repository.setVSBookmark(entry, bookmarks, new XPrincipal(user));
   }

   private static RenameInfo tableRename(AssetEntry ws, String oname, String nname) {
      return new RenameInfo(oname, nname, RenameInfo.ASSET | RenameInfo.TABLE, ws.toIdentifier());
   }

   /**
    * Rename as the composer does: change an open worksheet, collect the renames, store it and
    * run the transform.
    *
    * @param names pairs of old and new names, "table.column" for a column.
    */
   private RenameDependencyInfo renameInWorksheet(AssetEntry entry, String... names)
      throws Exception
   {
      Worksheet ws = loadWorksheet(entry);

      for(Assembly assembly : ws.getAssemblies()) {
         ((AbstractWSAssembly) assembly).setOldName(assembly.getName());

         if(assembly instanceof AbstractTableAssembly table) {
            DependencyTransformer.initTableColumnOldNames(table, true);
         }
      }

      for(int i = 0; i < names.length; i += 2) {
         if(ws.getAssembly(names[i]) != null) {
            assertTrue(ws.renameAssembly(names[i], names[i + 1], true));
         }
         else {
            int dot = names[i].lastIndexOf('.');
            AbstractTableAssembly table =
               (AbstractTableAssembly) ws.getAssembly(names[i].substring(0, dot));
            ColumnRef column = (ColumnRef)
               table.getColumnSelection(false).getAttribute(names[i].substring(dot + 1));
            column.setAlias(names[i + 1]);
         }
      }

      RenameDependencyInfo dinfo =
         DependencyTransformer.createRenameInfo(ws, entry, entry.toIdentifier());
      assertTrue(dinfo.getAssetObjects().length > 0, "no dependents to rename");
      repository.setSheet(entry, ws, null, true);
      assertTrue(DependencyTransformer.renameDep(dinfo, false));
      return dinfo;
   }

   private static void transform(AssetEntry entry, RenameInfo... infos) {
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      dinfo.addRenameInfos(entry, Arrays.asList(infos));
      assertTrue(DependencyTransformer.renameDep(dinfo, false));
   }

   // the expected states of allAssemblies() in a bookmark, and name and state of other assemblies
   private static Map<String, String> allStates(String source, String measure, String... others) {
      String table = source.substring(source.indexOf('.') + 1);
      Map<String, String> states = new TreeMap<>();
      states.put("Chart1", source + " Max(" + measure + ")");
      states.put("Crosstab1", source + " Max(" + measure + ")");
      states.put("Calc1", source + " " + measure);
      states.put("Box1_list", "[" + table + "] " + measure);
      states.put("CF", table + " field['" + measure + "']*2");

      for(int i = 0; i < others.length; i += 2) {
         states.put(others[i], others[i + 1]);
      }

      return states;
   }

   private static void assertStates(Map<String, String> expected, Viewsheet vs) {
      assertEquals(new TreeMap<>(expected), describe(vs));
   }

   // the source and binding of every assembly and calculated field by name
   private static Map<String, String> describe(Viewsheet vs) {
      Map<String, String> states = new TreeMap<>();

      for(Assembly assembly : vs.getAssemblies()) {
         String name = assembly.getName();

         if(assembly instanceof ChartVSAssembly chart) {
            states.put(name, describe(chart.getSourceInfo(), chart.getVSChartInfo().getYField(0)));
         }
         else if(assembly instanceof CrosstabVSAssembly crosstab) {
            states.put(name, describe(crosstab.getSourceInfo(),
                                      crosstab.getVSCrosstabInfo().getDesignAggregates()[0]));
         }
         else if(assembly instanceof CalcTableVSAssembly calc) {
            states.put(name, describe(calc.getSourceInfo()) + " " +
               calc.getTableLayout().getCellBinding(1, 1).getValue());
         }
         else if(assembly instanceof SelectionListVSAssembly list) {
            SelectionListVSAssemblyInfo info =
               (SelectionListVSAssemblyInfo) list.getVSAssemblyInfo();
            states.put(name, info.getTableNames() + " " + info.getMeasureValue());
         }
         else if(assembly instanceof OutputVSAssembly gauge) {
            states.put(name, "[" + ((ConditionList) gauge.getPreConditionList())
               .getAttribute(0).getAttribute() + "]");
         }
         else if(assembly instanceof Viewsheet embedded) {
            describe(embedded).forEach((key, value) -> states.put("VS1." + key, value));
         }
      }

      for(String table : vs.getCalcFieldSources()) {
         for(CalculateRef calc : vs.getCalcFields(table)) {
            states.put(calc.getName(),
                       table + " " + ((ExpressionRef) calc.getDataRef()).getExpression());
         }
      }

      return states;
   }

   private static String describe(SourceInfo source, DataRef ref) {
      VSAggregateRef aggregate = (VSAggregateRef) ref;
      return describe(source) + " " + aggregate.getFormulaValue() + "(" +
         aggregate.getColumnValue() + ")";
   }

   private static String describe(SourceInfo source) {
      return source.getPrefix() + "." + source.getSource();
   }

   @Configuration
   static class Beans {
      // the constructor is package private
      @Bean
      public DependencyStorageService dependencyStorageService(KeyValueStorageManager storage)
         throws Exception
      {
         Constructor<DependencyStorageService> ctor =
            DependencyStorageService.class.getDeclaredConstructor(KeyValueStorageManager.class);
         ctor.setAccessible(true);
         return ctor.newInstance(storage);
      }
   }
}
