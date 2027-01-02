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

import inetsoft.report.script.formula.NamedCellRange;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #86284: a freehand formula cell reads columns from data['key'], and a rename of a column
 * must reach the key, but nothing else in the formula.
 */
@Tag("core")
class CellFormulaRenamerTest {
   @ParameterizedTest
   @MethodSource
   void renamesColumn(String oname, String nname, String formula, String expected) {
      assertEquals(expected, rename(formula, oname, nname));
   }

   static Stream<Arguments> renamesColumn() {
      return Stream.of(
         // the reported cases
         Arguments.of("amount", "money", "sum(data['amount'])", "sum(data['money'])"),
         Arguments.of("amount", "money", "sum(data['amount@region:E'])",
                      "sum(data['money@region:E'])"),
         Arguments.of("amount", "money", "sum(data[\"amount\"])", "sum(data[\"money\"])"),
         Arguments.of("amount", "money", "sum(data.amount)", "sum(data.money)"),
         Arguments.of("amount", "total amount", "sum(data.amount)", "sum(data['total amount'])"),
         Arguments.of("amount", "money", "sum(data['{amount}'])", "sum(data['{money}'])"),
         Arguments.of("amount", "money", "sum(data['=amount * 2'])", "sum(data['=money * 2'])"),
         Arguments.of("amount", "money", "sum(data['amount?region == \"E\"'])",
                      "sum(data['money?region == \"E\"'])"),
         // group names, also with positional values and several groups
         Arguments.of("region", "area", "sum(data['amount@region:E'])",
                      "sum(data['amount@area:E'])"),
         Arguments.of("region", "area", "sum(data['amount@region:0'])",
                      "sum(data['amount@area:0'])"),
         Arguments.of("region", "area", "sum(data['amount@region:-1'])",
                      "sum(data['amount@area:-1'])"),
         Arguments.of("region", "area", "sum(data['amount@qty:2; region :E'])",
                      "sum(data['amount@qty:2; area :E'])"),
         Arguments.of("region", "area", "sum(data['*@region:E'])", "sum(data['*@area:E'])"),
         Arguments.of("region", "area", "sum(data['amount@=rowValue[\"region\"]:E'])",
                      "sum(data['amount@=rowValue[\"area\"]:E'])"),
         Arguments.of("region", "area", "sum(data['amount@=field[\"region\"]:E'])",
                      "sum(data['amount@=field[\"area\"]:E'])"),
         // the columns of a condition
         Arguments.of("region", "area", "sum(data['amount?region == \"E\"'])",
                      "sum(data['amount?area == \"E\"'])"),
         Arguments.of("region", "area", "sum(data['amount?field[\"region\"] == \"E\"'])",
                      "sum(data['amount?field[\"area\"] == \"E\"'])"),
         Arguments.of("region", "area", "sum(data['amount?rowValue[\"region\"] == \"E\"'])",
                      "sum(data['amount?rowValue[\"area\"] == \"E\"'])"),
         Arguments.of("region", "area",
                      "sum(data['amount@qty:3?region == \"E\" && qty > 1'])",
                      "sum(data['amount@qty:3?area == \"E\" && qty > 1'])"),
         Arguments.of("region", "new region", "sum(data['amount?region == \"E\"'])",
                      "sum(data['amount?rowValue[\\\"new region\\\"] == \"E\"'])"),
         Arguments.of("region", "new region", "sum(data[\"amount?region == 'E'\"])",
                      "sum(data[\"amount?rowValue[\\\"new region\\\"] == 'E'\"])"),
         // every occurrence in a formula, and nothing else in it
         Arguments.of("amount", "money",
                      "sum( data [ 'amount' ] ) / count(data[\"amount\"]) // amount",
                      "sum( data [ 'money' ] ) / count(data[\"money\"]) // amount"),
         // length and size are columns in a key with a group, condition or summary
         Arguments.of("size", "sz", "sum(data['size@region:E'])", "sum(data['sz@region:E'])"),
         Arguments.of("length", "len", "sum(data['length?qty > 1'])",
                      "sum(data['len?qty > 1'])"),
         Arguments.of("size", "sz", "sum(data['{size}'])", "sum(data['{sz}'])"),
         Arguments.of("size", "sz", "sum(data['amount@size:2'])", "sum(data['amount@sz:2'])"),
         // optional chaining
         Arguments.of("amount", "money", "sum(data?.amount)", "sum(data?.money)"),
         Arguments.of("amount", "money", "sum(data?.['amount'])", "sum(data?.['money'])"),
         Arguments.of("amount", "total amount", "sum(data?.amount)",
                      "sum(data?.['total amount'])"),
         // a column whose value is indexed or has a member read in a condition or =expression
         Arguments.of("region", "area", "sum(data['amount?region.toUpperCase() == \"E\"'])",
                      "sum(data['amount?area.toUpperCase() == \"E\"'])"),
         Arguments.of("region", "area", "sum(data['amount?region?.length > 1'])",
                      "sum(data['amount?area?.length > 1'])"),
         Arguments.of("region", "area", "sum(data['amount?region[0] == \"E\"'])",
                      "sum(data['amount?area[0] == \"E\"'])"),
         Arguments.of("amount", "money", "sum(data['=amount.toFixed(0)'])",
                      "sum(data['=money.toFixed(0)'])"),
         Arguments.of("orderdate", "odate",
                      "sum(data['amount?orderdate.getFullYear() == 2020'])",
                      "sum(data['amount?odate.getFullYear() == 2020'])"),
         Arguments.of("region", "new region",
                      "sum(data['amount?region.toUpperCase() == \"E\"'])",
                      "sum(data['amount?rowValue[\\\"new region\\\"].toUpperCase() == \"E\"'])"),
         // a column renamed to size or length is still renamed where the key has a group,
         // a summary or a condition
         Arguments.of("amount", "size", "sum(data['amount@region:E'])",
                      "sum(data['size@region:E'])"),
         Arguments.of("amount", "size", "sum(data['{amount}'])", "sum(data['{size}'])"),
         Arguments.of("amount", "length", "sum(data['amount?qty > 1'])",
                      "sum(data['length?qty > 1'])"),
         // Date is a column in a condition without new Date(, as TableRowScope reads it
         Arguments.of("Date", "OrderDate", "sum(data['qty?Date.getFullYear() == 2020'])",
                      "sum(data['qty?OrderDate.getFullYear() == 2020'])"),
         Arguments.of("Date", "D", "sum(data['qty?Date.now() > 1'])",
                      "sum(data['qty?D.now() > 1'])"),
         // a block or a function body is not a destructuring pattern
         Arguments.of("amount", "money", "if(x) { sum(data['amount']) }",
                      "if(x) { sum(data['money']) }"),
         Arguments.of("amount", "money", "if(data['amount'] > 1) { 1 }",
                      "if(data['money'] > 1) { 1 }"),
         Arguments.of("amount", "money", "Table1.map(function(r) { return data['amount']; })",
                      "Table1.map(function(r) { return data['money']; })"),
         Arguments.of("amount", "money", "f({a: data['amount']}, [data.amount])",
                      "f({a: data['money']}, [data.money])"));
   }

   @ParameterizedTest
   @MethodSource
   void keepsOtherText(String oname, String nname, String formula) {
      assertEquals(formula, rename(formula, oname, nname));
   }

   static Stream<Arguments> keepsOtherText() {
      return Stream.of(
         Arguments.of("amount", "money", "'amount:' + sum(data['qty'])"),
         Arguments.of("amount", "money", "\"amount\""),
         Arguments.of("amount", "money", "sum(data['qty@region:amount'])"),
         Arguments.of("amount", "money", "sum(data['qty@region:\"amount\"'])"),
         Arguments.of("E", "X", "sum(data['qty@region:E'])"),
         Arguments.of("amount", "money", "sum(data['qty?region == \"amount\"'])"),
         Arguments.of("amount", "money", "sum(data['qty?parameter.amount > 1'])"),
         Arguments.of("amount", "money", "sum(data['qty?amount(1) > 1'])"),
         Arguments.of("amount", "money", "sum(data['qty?$amount > 1'])"),
         Arguments.of("amount", "money", "sum(Table1['amount'])"),
         Arguments.of("amount", "money", "sum(data1['amount']) + sum(data2['amount'])"),
         Arguments.of("amount", "money", "sum(x.data['amount'])"),
         Arguments.of("amount", "money", "field['amount'] + rowValue['amount']"),
         Arguments.of("amount", "money", "var k = 'amount'; sum(data[k])"),
         Arguments.of("amount", "money", "var data = x; sum(data['amount'])"),
         Arguments.of("amount", "money", "/* data['amount'] */ 1"),
         Arguments.of("amount", "money", "data.amount()"),
         // a concatenated key is not renamed (a known limit)
         Arguments.of("region", "area", "sum(data['amount@region:' + 'E'])"),
         Arguments.of("amount", "money", "sum(data['amounts'])"),
         Arguments.of("amount", "money", "$amount"),
         // data.length and data.size are the row and column count of the table, not columns
         Arguments.of("length", "len", "sum(data['amount']) / data.length"),
         Arguments.of("size", "sz", "data.size"),
         Arguments.of("length", "len", "data['length']"),
         Arguments.of("size", "sz", "data[\"size\"]"),
         Arguments.of("size", "sz", "data?.size"),
         Arguments.of("length", "len", "data?.['length']"),
         // a parameter named data is not the data of the table
         Arguments.of("amount", "money",
                      "Table1.map(function(data) { return data['amount']; })"),
         Arguments.of("amount", "money", "Table1.map((data) => data['amount'])"),
         Arguments.of("amount", "money", "Table1.map(data => data['amount'])"),
         Arguments.of("amount", "money", "function f(a, data) { return data.amount; }"),
         Arguments.of("amount", "money", "try { x } catch(data) { data.amount }"),
         // names that a row script reads as other objects than a column
         Arguments.of("Math", "M", "sum(data['qty?Math.abs(qty) > 1'])"),
         Arguments.of("Date", "D", "sum(data['qty?Date.now() > new Date(0)'])"),
         Arguments.of("Date", "D", "sum(data['qty?Date > new Date(0)'])"),
         Arguments.of("Math", "M", "sum(data['qty?Math > 1'])"),
         Arguments.of("parameter", "p", "sum(data['qty?parameter.x > 1'])"),
         Arguments.of("rowValue", "rv", "sum(data['qty?rowValue.x > 1'])"),
         Arguments.of("field", "f", "sum(data['qty?field.x > 1'])"),
         // a parameter in a condition is not a column
         Arguments.of("region", "area",
                      "sum(data['qty?[1].some(function(region) { return region.x; })'])"),
         // a column renamed to size or length: data.size, data['size'] and data.length
         // read the column and row count, so the reference is kept
         Arguments.of("amount", "size", "sum(data['amount'])"),
         Arguments.of("amount", "size", "sum(data.amount)"),
         Arguments.of("amount", "length", "data.amount + data?.amount"),
         Arguments.of("amount", "length", "data?.['amount']"),
         // TableRow reads length as the column count, in a condition or =expression
         Arguments.of("region", "length", "sum(data['amount?region == \"E\"'])"),
         Arguments.of("region", "length", "sum(data['amount?rowValue[\"region\"] == \"E\"'])"),
         Arguments.of("amount", "length", "sum(data['=amount * 2'])"),
         Arguments.of("length", "len", "sum(data['amount?length > 5'])"),
         Arguments.of("length", "len", "sum(data['amount?field[\"length\"] > 5'])"),
         // the builtins that TableRowScope leaves to the global scope are never columns
         Arguments.of("region", "Math", "sum(data['amount?region == \"E\"'])"),
         Arguments.of("region", "Date", "sum(data['amount?region < new Date(0)'])"),
         // more ways to declare a data of its own
         Arguments.of("amount", "money", "function* g(data) { yield data['amount']; }"),
         Arguments.of("amount", "money", "var g = function*(data) { yield data.amount; }"),
         Arguments.of("amount", "money", "var o = { f(data) { return data['amount']; } }"),
         Arguments.of("amount", "money",
                      "Table1.map(function({data}) { return data['amount']; })"),
         Arguments.of("amount", "money", "Table1.map(([a, data]) => data['amount'])"),
         Arguments.of("amount", "money", "const {data} = x; data['amount']"),
         Arguments.of("amount", "money", "let [a, {b: data}] = x; data.amount"));
   }

   // the key is a script literal parsed as a range, so a name is escaped for both
   @ParameterizedTest
   @MethodSource
   void escapesNames(String oname, String nname, String formula, String expected) {
      assertEquals(expected, rename(formula, oname, nname));
   }

   static Stream<Arguments> escapesNames() {
      return Stream.of(
         Arguments.of("amount", "a@b", "data['amount']", "data['a\\\\@b']"),
         Arguments.of("a@b", "c", "data['a\\\\@b@region:E']", "data['c@region:E']"),
         Arguments.of("amount", "it's", "data['amount']", "data['it\\'s']"),
         Arguments.of("amount", "it's", "data[\"amount\"]", "data[\"it\\'s\"]"),
         Arguments.of("amount", "a:b", "data['amount@region:E']", "data['a:b@region:E']"),
         Arguments.of("region", "a:b", "data['amount@region:E']", "data['amount@a^_^b:E']"),
         Arguments.of("a:b", "c", "data['amount@a^_^b:E']", "data['amount@c:E']"),
         Arguments.of("region", "a;b", "data['amount@region:E']", "data['amount@a\\\\;b:E']"),
         Arguments.of("amount", "x?y", "data['amount@region:E']", "data['x\\\\?y@region:E']"),
         Arguments.of("region", "a?b", "data['amount?region == 1']",
                      "data['amount?rowValue[\\\"a\\\\?b\\\"] == 1']"),
         Arguments.of("amount", "money", "data['\\u0061mount']", "data['money']"),
         Arguments.of("region", "area", "data['amount\\x40region:E']",
                      "data['amount\\x40area:E']"));
   }

   // the new names must be read back by the range parser
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
      "a@b", "a:b", "a;b", "a?b", "a\\b", "a^_^b", "it's", "x=y", "{x}" })
   void escapedNamesParse(String nname) throws Exception {
      String key = literal(rename("data['amount@region:E']", "region", nname));
      NamedCellRange range = new NamedCellRange(key);
      assertEquals("amount", range.getColumn());
      assertEquals(java.util.Set.of(nname), range.getRuntimeGroups().keySet());

      key = literal(rename("data['amount@region:E']", "amount", nname));
      assertEquals(nname, new NamedCellRange(key).getColumn());
   }

   // the columns that take each other's names go through a temporary name
   @Test
   void swap() {
      String formula = "data['amount@region:E'] + data['qty?amount > 1']";
      formula = rename(formula, "amount", "ꀀ");
      formula = rename(formula, "qty", "amount");
      formula = rename(formula, "ꀀ", "qty");
      assertEquals("data['qty@region:E'] + data['amount?qty > 1']", formula);
   }

   @Test
   void cells() {
      Map<String, String> cells = Map.of("region", "area", "Sum_amount_", "Sum_money_");
      assertEquals("$area + $Sum_money_ + data['amount@region:$area'] + " +
                      "data['amount?field[\"region\"] == $area'] + x.$region + $regions",
                   CellFormulaRenamer.renameCells(
                      "$region + $Sum_amount_ + data['amount@region:$region'] + " +
                         "data['amount?field[\"region\"] == $region'] + x.$region + $regions",
                      cells));
      assertEquals("'$region'", CellFormulaRenamer.renameCells("'$region'", cells));
   }

   // a model column is Entity:attribute, and Entity^_^attribute in a group name
   @Test
   void modelColumns() {
      String formula = "sum(data['Cust:amount@Cust^_^region:$Cust_region']) + " +
         "sum(data['BigCust:amount']) + 'Cust:'";
      assertEquals("sum(data['Cust:money@Cust^_^region:$Cust_region']) + " +
                      "sum(data['BigCust:amount']) + 'Cust:'",
                   rename(formula, "Cust:amount", "Cust:money"));
      assertEquals("sum(data['Cust:amount@Cust^_^area:$Cust_region']) + " +
                      "sum(data['BigCust:amount']) + 'Cust:'",
                   rename(formula, "Cust:region", "Cust:area"));
      UnaryOperator<String> entity = name -> name.startsWith("Cust:") ?
         "Client" + name.substring(4) : name;
      assertEquals("sum(data['Client:amount@Client^_^region:$Cust_region']) + " +
                      "sum(data['BigCust:amount']) + 'Cust:'",
                   CellFormulaRenamer.renameColumns(formula, entity));
   }

   @Test
   void nothingToRename() {
      assertNull(CellFormulaRenamer.renameColumns(null, name -> "x"));
      assertEquals("", CellFormulaRenamer.renameColumns("", name -> "x"));
      assertEquals("data['", CellFormulaRenamer.renameColumns("data['", name -> "x"));
   }

   private static String rename(String formula, String oname, String nname) {
      return CellFormulaRenamer.renameColumns(formula,
                                              name -> name.equals(oname) ? nname : name);
   }

   // the value of the literal in data['...'], as the script engine reads it
   private static String literal(String formula) {
      String text = formula.substring(formula.indexOf('[') + 2, formula.lastIndexOf(']') - 1);
      StringBuilder value = new StringBuilder();

      for(int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);
         value.append(c == '\\' ? text.charAt(++i) : c);
      }

      return value.toString();
   }
}
