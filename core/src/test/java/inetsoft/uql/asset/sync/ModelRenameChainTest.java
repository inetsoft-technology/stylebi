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
package inetsoft.uql.asset.sync;

import inetsoft.report.CellBinding;
import inetsoft.report.GroupableCellBinding;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableLayout;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.portal.controller.database.LogicalModelService;
import inetsoft.web.portal.model.database.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #86267: if an attribute or entity of a logical model takes the old name of another one in
 * the same save (amount to qty and qty to qty_old, a swap, or the same for entities), the
 * dependents of the model must not end with both on one name. The renames are built by the real
 * {@code LogicalModelService.renameDependencies}, in the order the model editor sends them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModelRenameChainTest extends RenameTestSupport {
   private static final String PREFIX = "F/ds";
   private static final String MODEL = "Model";

   @TempDir
   Path tempDir;

   /**
    * @param spec the attribute renames of entity Cust in the editor's order, "old>new;old>new".
    */
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "d0 no chain,                   amount>amt;qty>q2,         amt,    q2",
      "a1 chain amount listed first,  amount>qty;qty>qty_old,    qty,    qty_old",
      "a2 chain qty listed first,     qty>qty_old;amount>qty,    qty,    qty_old",
      "b1 swap amount listed first,   amount>qty;qty>amount,     qty,    amount",
      "b2 swap qty listed first,      qty>amount;amount>qty,     qty,    amount",
      "three-way rotation,            amount>qty;qty>region;region>amount, qty, region"
   })
   void attributes(String label, String spec, String amount, String qty) throws Exception {
      AssetEntry ws = modelWorksheet("ws", "Cust.region", "Cust.amount", "Cust.qty");
      AssetEntry vsWs = viewsheet("vsws", onWorksheet(ws));
      AssetEntry vsModel = viewsheet("vsm", onModel("Cust:amount", "Cust:qty"));
      addBookmark(vsModel, ALICE);
      RenameDependencyInfo dinfo = modelSave(List.of(ws, vsModel), entity(spec, "Cust", "Cust"));

      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      String region = spec.contains("region>amount") ? "amount" : "region";
      assertEquals(List.of("Cust." + region, "Cust." + amount, "Cust." + qty), columns(ws));
      Map<String, String> onWs = new TreeMap<>(allStates("", "1", "Q", amount));
      onWs.putAll(allStates("", "2", "Q", qty));
      assertEquals(inDashboard(onWs), describe(load(vsWs)), "viewsheet on the worksheet");
      assertNoTemporaryName(getXml(ws));
      assertNoTemporaryName(getXml(vsWs));
      assertStates(Map.of("Chart1", "Model Max(Cust:" + amount + ")",
                          "Chart2", "Model Max(Cust:" + qty + ")",
                          "Crosstab1", "Model Max(Cust:" + amount + ")",
                          "Crosstab2", "Model Max(Cust:" + qty + ")"), vsModel, ALICE);
   }

   /**
    * The worksheet and the viewsheet use Cust.amount and Client.qty.
    *
    * @param specs the entity renames in the editor's order, "old>new[:attrOld>attrNew]" joined
    *              by ";".
    */
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "c1 swap Cust listed first,          Cust>Client;Client>Cust,                       Client.amount, Cust.qty",
      "c1 swap Client listed first,        Client>Cust;Cust>Client,                       Client.amount, Cust.qty",
      "c2 chain Cust listed first,         Cust>Client;Client>Client_old,                 Client.amount, Client_old.qty",
      "c3 chain Client listed first,       Client>Client_old;Cust>Client,                 Client.amount, Client_old.qty",
      "c4 chain Client listed first,       Client>Client_old;Cust>Client:amount>amt,      Client.amt,    Client_old.qty",
      "c4 chain Cust listed first,         Cust>Client:amount>amt;Client>Client_old,      Client.amt,    Client_old.qty",
      "c4 swap with attribute,             Cust>Client:amount>amt;Client>Cust,            Client.amt,    Cust.qty",
      "swaps of entities and attributes,   Cust>Client:amount>qty/qty>amount;Client>Cust, Client.qty,    Cust.qty",
      "renamed entity gets an old attribute, Cust>Client:amount>qty;Client>Client_old,    Client.qty,    Client_old.qty"
   })
   void entities(String label, String specs, String amount, String qty) throws Exception {
      entityCase(specs, "Cust", "Client", amount, qty);
   }

   // an entity whose name starts with the name of another one
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "swap Cust listed first,      Cust>Customer;Customer>Cust,        Customer.amount,  Cust.qty",
      "swap Customer listed first,  Customer>Cust;Cust>Customer,        Customer.amount,  Cust.qty",
      "chain into the longer name,  Cust>Customer;Customer>Customer_old, Customer.amount, Customer_old.qty",
      "chain into the shorter name, Customer>Cust;Cust>Cus,             Cus.amount,       Cust.qty"
   })
   void entityNamePrefix(String label, String specs, String amount, String qty) throws Exception {
      entityCase(specs, "Cust", "Customer", amount, qty);
   }

   private void entityCase(String specs, String entity1, String entity2, String amount,
                           String qty)
      throws Exception
   {
      AssetEntry ws = modelWorksheet("ws", entity1 + ".amount", entity2 + ".qty");
      AssetEntry vsModel = viewsheet("vsm", onModel(entity1 + ":amount", entity2 + ":qty"));
      addBookmark(vsModel, ALICE);
      List<String[]> entities = new ArrayList<>();

      for(String spec : specs.split(";")) {
         String[] parts = spec.split(":");
         String[] names = parts[0].split(">");
         entities.add(entity(parts.length > 1 ? parts[1].replace('/', ';') : "",
                             names[0], names[1]));
      }

      RenameDependencyInfo dinfo = modelSave(List.of(ws, vsModel), entities.toArray(String[][]::new));

      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      assertEquals(List.of(amount, qty), columns(ws));
      assertNoTemporaryName(getXml(ws));
      String amount1 = amount.replace('.', ':');
      String qty1 = qty.replace('.', ':');
      assertStates(Map.of("Chart1", "Model Max(" + amount1 + ")",
                          "Chart2", "Model Max(" + qty1 + ")",
                          "Crosstab1", "Model Max(" + amount1 + ")",
                          "Crosstab2", "Model Max(" + qty1 + ")"), vsModel, ALICE);
   }

   /**
    * A crosstab bound to the model whose row header sorts by the value of its aggregate. A
    * split save renames the entity first, so the entity rename must move the sort by value as
    * well, or the attribute rename written against the new entity no longer finds it.
    */
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "entity and chain amount listed first, Cust>Cust2:amount>qty/qty>qty_old,         Sum(Cust:amount),   Cust2:qty,    Sum(Cust2:qty)",
      "entity and chain qty listed first,    Cust>Cust2:qty>qty_old/amount>qty,         Sum(Cust:amount),   Cust2:qty,    Sum(Cust2:qty)",
      "entity and attribute swap,            Cust>Cust2:amount>amt/amt>amount,          Sum(Cust:amount),   Cust2:amt,    Sum(Cust2:amt)",
      "c4 chain Client listed first,         Client>Client_old;Cust>Client:amount>amt,  Sum(Cust:amount),   Client:amt,   Sum(Client:amt)",
      "c4 chain Cust listed first,           Cust>Client:amount>amt;Client>Client_old,  Sum(Cust:amount),   Client:amt,   Sum(Client:amt)",
      "unwrapped sort by value,              Cust>Cust2:amount>qty/qty>qty_old,         Cust:amount,        Cust2:qty,    Cust2:qty",
      "entity only,                          Cust>Cust2,                                Sum(Cust:amount),   Cust2:amount, Sum(Cust2:amount)",
      "entity whose name ends with the old,  Cust>Cust2,                                Sum(MyCust:amount), Cust2:amount, Sum(MyCust:amount)",
      "entity whose name ends after a space, Details>Info,                              Sum(Order Details:amount), Cust:amount, Sum(Order Details:amount)",
      "two columns of a spaced entity,       Cust>Client,                               'Correlation(Sales Cust:amount, Sales Cust:qty)', Client:amount, 'Correlation(Sales Cust:amount, Sales Cust:qty)'",
      "two columns of the renamed entity,    Cust>Client,                               'Correlation(Cust:amount, Cust:qty)', Client:amount, 'Correlation(Client:amount, Client:qty)'"
   })
   void sortByValue(String label, String specs, String sortBy, String aggregate,
                    String expected) throws Exception
   {
      Viewsheet vs = new Viewsheet(model(PREFIX, MODEL));
      addCrosstab(vs, "Crosstab1", new SourceInfo(SourceInfo.MODEL, PREFIX, MODEL),
                  "Cust:amount");
      ((VSDimensionRef) ((CrosstabVSAssembly) vs.getAssembly("Crosstab1"))
         .getVSCrosstabInfo().getDesignRowHeaders()[0]).setSortByColValue(sortBy);
      AssetEntry vsModel = viewsheet("vsm", vs);
      addBookmark(vsModel, ALICE);
      List<String[]> entities = new ArrayList<>();

      for(String spec : specs.split(";")) {
         String[] parts = spec.split(":");
         String[] names = parts[0].split(">");
         entities.add(entity(parts.length > 1 ? parts[1].replace('/', ';') : "",
                             names[0], names[1]));
      }

      RenameDependencyInfo dinfo = modelSave(List.of(vsModel), entities.toArray(String[][]::new));

      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      assertStates(Map.of("Crosstab1", "Model Max(" + aggregate + ")"), vsModel, ALICE);
      assertEquals(expected, sortBy(load(vsModel)), "dashboard");
      assertEquals(expected, sortBy(restore(vsModel, ALICE)), "bookmark");
   }

   /**
    * A freehand table on the model whose summary cell is grouped by the default name of the
    * group cell (Cust_region). A split save renames the entity first, so the entity rename must
    * move the group references to the new cell name as well.
    */
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "entity and chain amount listed first, Cust>Cust2:amount>region/region>state, Cust2:state,  Cust2:region, Cust2_state",
      "entity and chain region listed first, Cust>Cust2:region>state/amount>region, Cust2:state,  Cust2:region, Cust2_state",
      "entity and attribute swap,            Cust>Cust2:amount>region/region>amount, Cust2:amount, Cust2:region, Cust2_amount",
      "c4 chain Client listed first,         Client>Client_old;Cust>Client:region>state, Client:state, Client:amount, Client_state",
      "c4 chain Cust listed first,           Cust>Client:region>state;Client>Client_old, Client:state, Client:amount, Client_state",
      "entity only,                          Cust>Cust2,                             Cust2:region, Cust2:amount, Cust2_region",
      "other entity,                         Other>Other2,                           Cust:region,  Cust:amount,  Cust_region"
   })
   void freehandGroups(String label, String specs, String group, String summary,
                       String groupName) throws Exception
   {
      Viewsheet vs = new Viewsheet(model(PREFIX, MODEL));
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, "Calc1");
      calc.setSourceInfo(new SourceInfo(SourceInfo.MODEL, PREFIX, MODEL));
      TableCellBinding groupCell = TableCellBinding.getGroupBinding("Cust:region");
      groupCell.setExpansion(GroupableCellBinding.EXPAND_V);
      calc.getTableLayout().setCellBinding(1, 0, groupCell);
      // a named cell is referenced by its name, which no rename changes
      TableCellBinding named = TableCellBinding.getGroupBinding("Cust:region");
      named.setCellName("grp");
      calc.getTableLayout().setCellBinding(0, 0, named);
      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "Cust:amount");
      cell.setBType(CellBinding.SUMMARY);
      cell.setFormula("Sum");
      cell.setRowGroup("Cust_region");
      cell.setMergeRowGroup("Cust_region");
      cell.setColGroup("grp");
      calc.getTableLayout().setCellBinding(1, 1, cell);
      vs.addAssembly(calc);
      AssetEntry vsModel = viewsheet("vsf", vs);
      List<String[]> entities = new ArrayList<>();

      for(String spec : specs.split(";")) {
         String[] parts = spec.split(":");
         String[] names = parts[0].split(">");
         entities.add(entity(parts.length > 1 ? parts[1].replace('/', ';') : "",
                             names[0], names[1]));
      }

      RenameDependencyInfo dinfo = modelSave(List.of(vsModel), entities.toArray(String[][]::new));

      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      TableLayout layout = ((CalcTableVSAssembly) load(vsModel).getAssembly("Calc1"))
         .getTableLayout();
      TableCellBinding ngroup = (TableCellBinding) layout.getCellBinding(1, 0);
      TableCellBinding nnamed = (TableCellBinding) layout.getCellBinding(0, 0);
      TableCellBinding ncell = (TableCellBinding) layout.getCellBinding(1, 1);
      assertEquals(group, ngroup.getValue(), "group cell");
      assertEquals(groupName, ngroup.getRuntimeCellName(), "group cell name");
      assertEquals(summary, ncell.getValue(), "summary cell");
      assertEquals(groupName, ncell.getRowGroup(), "rowGroup");
      assertEquals(groupName, ncell.getMergeRowGroup(), "mergeRowGrp");
      assertEquals(group, nnamed.getValue(), "named cell");
      assertEquals("grp", ncell.getColGroup(), "colGroup of the named cell");
   }

   private static String sortBy(Viewsheet vs) {
      return ((VSDimensionRef) ((CrosstabVSAssembly) vs.getAssembly("Crosstab1"))
         .getVSCrosstabInfo().getDesignRowHeaders()[0]).getSortByColValue();
   }

   // e1: a schedule task gets what the worksheet passes on
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "swap amount listed first,  amount>qty;qty>amount,  qty, amount",
      "swap qty listed first,     qty>amount;amount>qty,  qty, amount",
      "chain qty listed first,    qty>qty_old;amount>qty, qty, qty_old",
      "no chain,                  amount>amt;qty>q2,      amt, q2"
   })
   void taskThroughWorksheet(String label, String spec, String amount, String qty)
      throws Exception
   {
      AssetEntry ws = modelWorksheet("ws", "Cust.region", "Cust.amount", "Cust.qty");
      viewsheet("vsws", onWorksheet(ws)); // the worksheet passes on to its dependents
      RenameDependencyInfo dinfo = modelSave(List.of(ws), entity(spec, "Cust", "Cust"));
      List<RenameInfo> passed = new ArrayList<>();

      for(RenameDependencyInfo causes :
         AssetDependencyTransformer.renameDep(ws, null, dinfo.getRenameInfo(ws), false))
      {
         for(AssetObject dependent : causes == null ? new AssetObject[0] :
            causes.getAssetObjects())
         {
            passed = causes.getRenameInfo(dependent);
         }
      }

      assertFalse(passed.isEmpty());
      AssetEntry task = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                       AssetEntry.Type.SCHEDULE_TASK, "/task", null, ORG);
      Path file = tempDir.resolve("task.xml");
      Files.writeString(file,
         "<Task><Action><queryEntry><assetEntry scope=\"1\" type=\"" +
         AssetEntry.Type.TABLE.id() + "\"><path><![CDATA[" + ws.getPath() + "/Q" +
         "]]></path></assetEntry></queryEntry><queryParameters><map><entry><key>p1</key>" +
         "<value><![CDATA[amount]]></value></entry><entry><key>p2</key>" +
         "<value><![CDATA[qty]]></value></entry></map></queryParameters></Action></Task>");
      RenameDependencyInfo tinfo = new RenameDependencyInfo();
      tinfo.setRenameInfo(task, passed);
      tinfo.setAssetFile(task, file.toFile());

      assertTrue(DependencyTransformer.renameDep(tinfo, false));

      String result = Files.readString(file);
      assertNoTemporaryName(result);
      Matcher matcher = Pattern.compile("<value><!\\[CDATA\\[(.*?)]]>").matcher(result);
      List<String> values = new ArrayList<>();

      while(matcher.find()) {
         values.add(matcher.group(1));
      }

      assertEquals(List.of(amount, qty), values);
   }

   // e1: task parameters that hold entity.attribute follow the renames the worksheet passes on
   @ParameterizedTest(name = "{0}")
   @CsvSource({
      "attr swap,            Cust>Cust:amount>qty/qty>amount,                        Cust.qty,      Cust.amount",
      "attr no chain,        Cust>Cust:amount>amt/qty>q2,                            Cust.amt,      Cust.q2",
      "c4 Client first,      Client>Client_old;Cust>Client:amount>amt,               Client.amt,    Client_old.qty",
      "c4 Cust first,        Cust>Client:amount>amt;Client>Client_old,               Client.amt,    Client_old.qty",
      "entity no chain attr, Cust>Cust2:amount>amt;Client>Client,                    Cust2.amt,     Client.qty",
      "entity swap,          Cust>Client;Client>Cust,                                Client.amount, Cust.qty"
   })
   void taskEntityParameters(String label, String specs, String amount, String qty)
      throws Exception
   {
      boolean single = !specs.contains("Client");
      AssetEntry ws = single ? modelWorksheet("ws", "Cust.amount", "Cust.qty")
         : modelWorksheet("ws", "Cust.amount", "Client.qty");
      viewsheet("vsws", onWorksheet(ws));
      List<String[]> entities = new ArrayList<>();

      for(String spec : specs.split(";")) {
         String[] parts = spec.split(":");
         String[] names = parts[0].split(">");
         entities.add(entity(parts.length > 1 ? parts[1].replace('/', ';') : "",
                             names[0], names[1]));
      }

      RenameDependencyInfo dinfo = modelSave(List.of(ws), entities.toArray(String[][]::new));
      List<RenameInfo> passed = new ArrayList<>();

      for(RenameDependencyInfo causes :
         AssetDependencyTransformer.renameDep(ws, null, dinfo.getRenameInfo(ws), false))
      {
         for(AssetObject dependent : causes == null ? new AssetObject[0] :
            causes.getAssetObjects())
         {
            passed = causes.getRenameInfo(dependent);
         }
      }

      AssetEntry task = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                       AssetEntry.Type.SCHEDULE_TASK, "/task", null, ORG);
      Path file = tempDir.resolve("task.xml");
      String p2 = single ? "Cust.qty" : "Client.qty";
      Files.writeString(file,
         "<Task><Action><queryEntry><assetEntry scope=\"1\" type=\"" +
         AssetEntry.Type.TABLE.id() + "\"><path><![CDATA[" + ws.getPath() + "/Q" +
         "]]></path></assetEntry></queryEntry><queryParameters><map><entry><key>p1</key>" +
         "<value><![CDATA[Cust.amount]]></value></entry><entry><key>p2</key>" +
         "<value><![CDATA[" + p2 + "]]></value></entry></map></queryParameters></Action></Task>");
      RenameDependencyInfo tinfo = new RenameDependencyInfo();
      tinfo.setRenameInfo(task, passed);
      tinfo.setAssetFile(task, file.toFile());
      assertTrue(DependencyTransformer.renameDep(tinfo, false));

      String result = Files.readString(file);
      assertNoTemporaryName(result);
      Matcher matcher = Pattern.compile("<value><!\\[CDATA\\[(.*?)]]>").matcher(result);
      List<String> values = new ArrayList<>();

      while(matcher.find()) {
         values.add(matcher.group(1));
      }

      assertEquals(List.of(amount, qty), values);
   }

   // the pending pass of an open sheet renames the document, not the bookmarks
   @Test
   void pendingPassOfOpenSheet() throws Exception {
      AssetEntry ws = modelWorksheet("ws", "Cust.region", "Cust.amount", "Cust.qty");
      AssetEntry vsModel = viewsheet("vsm", onModel("Cust:amount", "Cust:qty"));
      addBookmark(vsModel, ALICE);
      RenameDependencyInfo dinfo = modelSave(List.of(ws, vsModel),
                                             entity("amount>qty;qty>amount", "Cust", "Cust"));
      dinfo.setUpdateStorage(false);

      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      assertEquals(List.of("Cust.region", "Cust.qty", "Cust.amount"), columns(ws));
      assertEquals(Map.of("Chart1", "Model Sum(Cust:qty)", "Chart2", "Model Sum(Cust:amount)",
                          "Crosstab1", "Model Sum(Cust:qty)",
                          "Crosstab2", "Model Sum(Cust:amount)"), describe(load(vsModel)));
      assertEquals(Map.of("Chart1", "Model Max(Cust:amount)", "Chart2", "Model Max(Cust:qty)",
                          "Crosstab1", "Model Max(Cust:amount)",
                          "Crosstab2", "Model Max(Cust:qty)"),
                   describe(restore(vsModel, ALICE)));
      assertNoTemporaryName(getXml(ws));
      assertNoTemporaryName(getXml(vsModel));
   }

   // f1: 40 entity and attribute renames in one save, with a swap of two entities
   @Test
   void manyRenamesInOneSave() throws Exception {
      AssetEntry ws = modelWorksheet("ws", "E0.a0", "E1.a1", "E3.a8");
      String[][] entities = new String[4][];
      String[] names = { "E1", "E0", "N2", "N3" };

      for(int i = 0; i < 4; i++) {
         StringBuilder spec = new StringBuilder();

         for(int j = 0; j < 9; j++) {
            spec.append(j == 0 ? "" : ";").append("a").append(j).append(">b").append(j);
         }

         entities[i] = entity(spec.toString(), "E" + i, names[i]);
      }

      RenameDependencyInfo dinfo = modelSave(List.of(ws), entities);

      assertEquals(40, dinfo.getRenameInfo(ws).size());
      assertTrue(DependencyTransformer.renameDep(dinfo, false));
      assertEquals(List.of("E1.b0", "E0.b1", "N3.b8"), columns(ws));
      assertNoTemporaryName(getXml(ws));
   }

   // the queued list has the attributes, then the entities, each in the order of the model
   @Test
   void queuedOrderIsTheModelOrder() throws Exception {
      AssetEntry ws = modelWorksheet("ws", "Cust.amount");
      RenameDependencyInfo dinfo = modelSave(List.of(ws),
                                             entity("qty>qty_old;amount>qty", "Cust", "Client"),
                                             entity("x>y", "Other", "Other2"));

      assertEquals(List.of("Cust.qty>Client.qty_old", "Cust.amount>Client.qty",
                           "Other.x>Other2.y", "Cust>Client", "Other>Other2"),
                   dinfo.getRenameInfo(ws).stream()
                      .map(info -> info.getOldName() + ">" + info.getNewName()).toList());
   }

   @Test
   void splitKeepsTheRenamesOfTheList() throws Exception {
      AssetEntry ws = modelWorksheet("ws", "Cust.amount");
      RenameDependencyInfo dinfo = modelSave(List.of(ws),
                                             entity("amount>qty;qty>amount", "Cust", "Client"),
                                             entity("", "Client", "Cust"));
      List<RenameInfo> infos = List.copyOf(dinfo.getRenameInfo(ws));
      List<String> names = infos.stream()
         .map(info -> info.getOldName() + ">" + info.getNewName() + ">" + info.getTable() + ">" +
            info.getOldEntity()).toList();

      List<RenameInfo> split = AssetDependencyTransformer.splitModelRenames(infos);

      // 2 entities and 2 attributes, each in two steps
      assertEquals(8, split.size());
      assertEquals(names, infos.stream()
         .map(info -> info.getOldName() + ">" + info.getNewName() + ">" + info.getTable() + ">" +
            info.getOldEntity()).toList());
      assertTrue(split.stream().allMatch(info -> PREFIX.equals(info.getPrefix()) &&
         MODEL.equals(info.getSource())));
      assertEquals(List.of("Cust", "Client"),
                   split.subList(0, 2).stream().map(RenameInfo::getOldName).toList());
      assertEquals(List.of("Client", "Cust"),
                   split.subList(2, 4).stream().map(RenameInfo::getNewName).toList());
      // the attributes are renamed in their new entity
      assertEquals(List.of("Client.amount", "Client.qty"),
                   split.subList(4, 6).stream().map(RenameInfo::getOldName).toList());
      assertEquals(List.of("Client.qty", "Client.amount"),
                   split.subList(6, 8).stream().map(RenameInfo::getNewName).toList());
      assertTrue(split.subList(4, 8).stream()
                    .allMatch(info -> "Client".equals(info.getOldEntity()) &&
                       "Client".equals(info.getTable())));
   }

   @Test
   void noChainReturnsSameList() throws Exception {
      AssetEntry ws = modelWorksheet("ws", "Cust.amount");
      List<RenameInfo> infos = modelSave(List.of(ws),
                                         entity("amount>qty", "Cust", "Client"),
                                         entity("qty>x", "Other", "Other")).getRenameInfo(ws);

      assertSame(infos, AssetDependencyTransformer.splitModelRenames(infos));
   }

   /**
    * @return the entity spec { oldEntity, newEntity, oldAttr, newAttr, ... }.
    */
   private static String[] entity(String attributes, String oname, String nname) {
      List<String> spec = new ArrayList<>(List.of(oname, nname));

      for(String rename : attributes.split(";")) {
         if(!rename.isBlank()) {
            spec.addAll(List.of(rename.trim().split(">")));
         }
      }

      return spec.toArray(String[]::new);
   }

   /**
    * Save a model as the model editor does, and get the task it queues.
    */
   private RenameDependencyInfo modelSave(List<AssetEntry> dependents, String[]... entities)
      throws Exception
   {
      String key = DependencyTool.getAssetId(
         DependencyTransformer.getSourceUnique(PREFIX, MODEL), AssetEntry.Type.LOGIC_MODEL);
      DependenciesInfo info = new DependenciesInfo();
      info.setDependencies(new ArrayList<>(dependents));
      DependencyStorageService.getInstance().put(key, info);

      LogicalModelDefinition def = new LogicalModelDefinition();
      def.setName(MODEL);
      List<EntityModel> list = new ArrayList<>();

      for(String[] spec : entities) {
         EntityModel entity = new EntityModel();
         entity.setOldName(spec[0]);
         entity.setName(spec[1]);
         List<XAttributeModel> attributes = new ArrayList<>();

         for(int i = 2; i < spec.length; i += 2) {
            XAttributeModel attribute = new XAttributeModel();
            attribute.setOldName(spec[i]);
            attribute.setName(spec[i + 1]);
            attributes.add(attribute);
         }

         entity.setAttributes(attributes);
         list.add(entity);
      }

      def.setEntities(list);
      RenameTransformHandler handler = mock(RenameTransformHandler.class);
      Constructor<?> ctor = LogicalModelService.class.getConstructors()[0];
      Object[] args = new Object[ctor.getParameterCount()];
      args[args.length - 1] = handler;
      LogicalModelService service = (LogicalModelService) ctor.newInstance(args);
      Method method = LogicalModelService.class.getDeclaredMethod(
         "renameDependencies", String.class, String.class, LogicalModelDefinition.class);
      method.setAccessible(true);
      method.invoke(service, PREFIX, MODEL, def);
      ArgumentCaptor<RenameDependencyInfo> captor =
         ArgumentCaptor.forClass(RenameDependencyInfo.class);
      verify(handler, times(1)).addTransformTask(captor.capture());
      return captor.getValue();
   }

   /**
    * Store a worksheet with table Q bound to the model.
    *
    * @param columns the columns as "entity.attribute".
    */
   private AssetEntry modelWorksheet(String name, String... columns) throws Exception {
      Worksheet ws = new Worksheet();
      BoundTableAssembly bound = new BoundTableAssembly(ws, "Q");
      bound.setSourceInfo(new SourceInfo(SourceInfo.MODEL, PREFIX, MODEL));
      ColumnSelection selection = new ColumnSelection();

      for(String column : columns) {
         String[] names = column.split("\\.");
         selection.addAttribute(new ColumnRef(new AttributeRef(names[0], names[1])));
      }

      bound.setColumnSelection(selection, false);
      ws.addAssembly(bound);
      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, name);
      repository.setSheet(entry, ws, null, true);
      return entry;
   }

   private List<String> columns(AssetEntry ws) throws Exception {
      ColumnSelection selection = ((TableAssembly) ((Worksheet) loadSheet(ws))
         .getAssembly("Q")).getColumnSelection(false);
      List<String> names = new ArrayList<>();

      for(int i = 0; i < selection.getAttributeCount(); i++) {
         DataRef ref = selection.getAttribute(i);
         names.add(ref.getEntity() + "." + ref.getAttribute());
      }

      return names;
   }

   private static Viewsheet onWorksheet(AssetEntry ws) {
      Viewsheet vs = addAll(new Viewsheet(ws), "1", table("Q"), "amount");
      return addAll(vs, "2", table("Q"), "qty");
   }

   private static Viewsheet onModel(String measure1, String measure2) {
      Viewsheet vs = new Viewsheet(model(PREFIX, MODEL));
      SourceInfo source = new SourceInfo(SourceInfo.MODEL, PREFIX, MODEL);
      addChart(vs, "Chart1", source, measure1);
      addChart(vs, "Chart2", source, measure2);
      addCrosstab(vs, "Crosstab1", source, measure1);
      addCrosstab(vs, "Crosstab2", source, measure2);
      return vs;
   }
}
