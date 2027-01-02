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

import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #86280: a worksheet column rename rewrites the expressions of a dashboard's calculated
 * fields and of dependent worksheets' expression columns. A script expression must stay valid
 * JavaScript when the new name has a quote, and field["old"] must be renamed as well as
 * field['old']. A SQL expression (the sql option on, the default) keeps field['...'], the only
 * form the SQL push-down reads. No Spring context: only the XML rewrite is run.
 */
@Tag("core")
class AssetDependencyTransformerExpressionQuoteTest {
   @Test
   void scriptCalcFieldGetsDoubleQuotesForANameWithAnApostrophe() throws Exception {
      assertEquals("field[\"Customer's Total\"]*2",
                   renameCalcField("field['amount']*2", false, "amount", "Customer's Total"));
   }

   @Test
   void doubleQuotedReadIsRenamed() throws Exception {
      assertEquals("field[\"Customer's Total\"]*2",
                   renameCalcField("field[\"amount\"]*2", false, "amount", "Customer's Total"));
      assertEquals("field[\"Total\"]*2",
                   renameCalcField("field[\"amount\"]*2", true, "amount", "Total"));
   }

   @Test
   void renameBackFromANameWithAnApostrophe() throws Exception {
      assertEquals("field[\"amount\"]*2",
                   renameCalcField("field[\"Customer's Total\"]*2", false,
                                   "Customer's Total", "amount"));
   }

   @Test
   void doubleQuotedReadSwitchesToSingleQuotesForANameWithADoubleQuote() throws Exception {
      assertEquals("field['Say \"Hi\"']*2",
                   renameCalcField("field[\"amount\"]*2", false, "amount", "Say \"Hi\""));
   }

   @Test
   void plainNameKeepsTheSingleQuotedForm() throws Exception {
      assertEquals("field['Total']*2 + field['Total']",
                   renameCalcField("field['amount']*2 + field['amount']", false, "amount",
                                   "Total"));
   }

   @Test
   void sqlCalcFieldKeepsTheSingleQuotedForm() throws Exception {
      // PreAssetQuery pushes field['Customer's Total'] down as a."Customer's Total"
      assertEquals("field['Customer's Total']*2",
                   renameCalcField("field['amount']*2", true, "amount", "Customer's Total"));
   }

   @Test
   void expressionColumnOfADependentWorksheetFollowsItsSqlOption() throws Exception {
      assertEquals("field[\"Customer's Total\"] + 1",
                   renameWSExpression("field['amount'] + 1", false));
      assertEquals("field['Customer's Total'] + 1",
                   renameWSExpression("field['amount'] + 1", true));
   }

   // a dashboard calculated field on worksheet table Sales (state allcalc), after
   // Sales.oname -> nname
   private static String renameCalcField(String expression, boolean sql, String oname,
                                         String nname)
      throws Exception
   {
      String xml = "<viewsheet><allcalc><tname><![CDATA[Sales]]></tname><values><value>" +
         "<dataRef class=\"inetsoft.uql.viewsheet.CalculateRef\"" + (sql ? "" : " sql=\"false\"") +
         "><dataRef class=\"inetsoft.uql.erm.ExpressionRef\" name=\"calc\">" +
         "<![CDATA[" + expression + "]]></dataRef></dataRef>" +
         "</value></values></allcalc></viewsheet>";
      Element root = parse(xml);
      transformer().renameVSCalcRefs(root, columnRename(oname, nname));
      return Tool.getValue(root.getElementsByTagName("dataRef").item(1));
   }

   // an expression column of a worksheet table, after Sales.amount -> Customer's Total
   private static String renameWSExpression(String expression, boolean sql) throws Exception {
      String xml = "<dataRef class=\"inetsoft.uql.asset.ColumnRef\"" +
         (sql ? "" : " sql=\"false\"") +
         "><dataRef class=\"inetsoft.uql.erm.ExpressionRef\" name=\"e\">" +
         "<![CDATA[" + expression + "]]></dataRef></dataRef>";
      Element column = parse(xml);
      Element exp = (Element) column.getElementsByTagName("dataRef").item(0);
      transformer().renameExpressionRef(exp, columnRename("amount", "Customer's Total"), ".");
      return Tool.getValue(exp);
   }

   private static AssetWSDependencyTransformer transformer() {
      return new AssetWSDependencyTransformer(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "vs", null));
   }

   private static RenameInfo columnRename(String oname, String nname) {
      return new RenameInfo(oname, nname, RenameInfo.ASSET | RenameInfo.COLUMN, "Sales");
   }

   private static Element parse(String xml) throws Exception {
      return Tool.parseXML(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                           "UTF-8", false, false).getDocumentElement();
   }
}
