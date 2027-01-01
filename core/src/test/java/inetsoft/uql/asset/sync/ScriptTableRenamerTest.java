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

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The rename of a worksheet table or column in the text of a script. A script that works must
 * never be broken, so a name that may be something else than the table is not changed.
 * <p>
 * <code>W:</code> stands for the renamed worksheet in a query, <code>X:</code> for another one.
 */
@Tag("core")
class ScriptTableRenamerTest {
   @ParameterizedTest
   @ValueSource(strings = {
      "runQuery('W:Sales').length",
      "runQuery(\"W:Sales\").length",
      "runQuery(`W:Sales`).length",
      "runQuery( 'W:Sales' ).length",
      "runQuery /* c */ ('W:Sales', [['p', 1]]).length",
      "XUtil.runQuery('W:Sales')",
      "var a = runQuery('W:Sales'); var b = runQuery(\"W:Sales\")",
      // the name is held in a variable, and used in a call too
      "var n = 'W:Sales'; runQuery(n); runQuery('W:Sales')",
      "// it's the sales\nvar a = runQuery('W:Sales')",
      "`${runQuery('W:Sales').length}`",
      "var Sales = runQuery('X:Sales'); runQuery('W:Sales')",
      "return /'/.test(a) ? 1 : 2;\nrunQuery('W:Sales')",
   })
   void tableInQuery(String script) {
      String expected = script.replace("W:Sales", "W:Revenue");
      assertEquals(expected, renameTable(script, "Sales", "Revenue"));
      assertEquals(expected, ScriptTableRenamer.renameTable(script, table("Sales", false), "Revenue"),
                   "the worksheet is not the base");
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "runQuery('W:SalesDetail')", "runQuery('X:Sales')", "runQuery('W')", "runQuery('W:sales')",
      "runQuery('W:' + 'Sales')", "'W:Sales'", "// runQuery('W:Sales')", "\"runQuery('W:Sales')\"",
      "/runQuery('W:Sales')/.test(a)", "runQuery('W:Sales' + x)", "runQuery('W:Sales", "runQuery(",
   })
   void otherQueryIsKept(String script) {
      assertEquals(script, renameTable(script, "Sales", "Revenue"));
   }

   @Test
   void queryBesideOneWithTheSamePrefix() {
      assertEquals("runQuery('W:SalesDetail') + runQuery('W:Revenue') + 'W:Sales2'",
                   renameTable("runQuery('W:SalesDetail') + runQuery('W:Sales') + 'W:Sales2'",
                               "Sales", "Revenue"));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
      worksheet['Sales'].length            | worksheet['Revenue'].length
      worksheet[ "Sales" ].length          | worksheet[ "Revenue" ].length
      worksheet.Sales.length               | worksheet.Revenue.length
      viewsheet['Sales'].length            | viewsheet['Revenue'].length
      Sales.length                         | Revenue.length
      Sales.length + 1.5e3 + .5            | Revenue.length + 1.5e3 + .5
      a?.5:Sales.length                    | a?.5:Revenue.length
      f(Sales)                             | f(Revenue)
      f(a, Sales, b)                       | f(a, Revenue, b)
      [a, Sales]                           | [a, Revenue]
      true ? Sales : null                  | true ? Revenue : null
      true ? null : Sales                  | true ? null : Revenue
      var q = Sales; q.length              | var q = Revenue; q.length
      if(Sales) { Sales.length }           | if(Revenue) { Revenue.length }
      for(var i in Sales) { i }            | for(var i in Revenue) { i }
      for(var i of Sales) { i }            | for(var i of Revenue) { i }
      var a = {b: Sales}                   | var a = {b: Revenue}
      toList(...Sales)                     | toList(...Revenue)
      Sales == null                        | Revenue == null
      Sales /* Sales */ .length // Sales   | Revenue /* Sales */ .length // Sales
      'Sales' + Sales.length + "Sales"     | 'Sales' + Revenue.length + "Sales"
      `Sales ${Sales.length} Sales`        | `Sales ${Revenue.length} Sales`
      `${`${Sales.length}`} ${Sales}`      | `${`${Revenue.length}`} ${Revenue}`
      `${/* c */ Sales}` + Sales.length    | `${/* c */ Revenue}` + Revenue.length
      `${Sales.length}`                    | `${Revenue.length}`
      `a ${Sales['amount']} b`             | `a ${Revenue['amount']} b`
      `${worksheet['Sales'].length}`       | `${worksheet['Revenue'].length}`
      `${viewsheet.Sales.length}`          | `${viewsheet.Revenue.length}`
      `${`a ${`b ${Sales}`}`}`             | `${`a ${`b ${Revenue}`}`}`
      `\\${Sales} ${Sales.length}`         | `\\${Sales} ${Revenue.length}`
      `$${Sales.length}`                   | `$${Revenue.length}`
      String.raw`\\${Sales} ${Sales}`      | String.raw`\\${Sales} ${Revenue}`
      tag`x ${Sales} Sales`                | tag`x ${Revenue} Sales`
      `${ {a: 1}.a } Sales ${Sales.length}` | `${ {a: 1}.a } Sales ${Revenue.length}`
      `${ '}' + Sales.length } Sales`      | `${ '}' + Revenue.length } Sales`
      `${ "}`" + Sales.length } Sales`     | `${ "}`" + Revenue.length } Sales`
      `a` + `${b}` + Sales.length          | `a` + `${b}` + Revenue.length
      /Sales/g.test(a) + Sales.length      | /Sales/g.test(a) + Revenue.length
      Sales.length / 2 + b.Sales / 2       | Revenue.length / 2 + b.Sales / 2
      case Sales: break                    | case Revenue: break
      a.Sales + Sales2 + $Sales + Sales    | a.Sales + Sales2 + $Sales + Revenue
      typeof Sales                         | typeof Revenue
      Sales?.length                        | Revenue?.length
      var Sales = 1; worksheet['Sales']    | var Sales = 1; worksheet['Revenue']
      """)
   void tableReference(String script, String expected) {
      assertEquals(expected, renameTable(script, "Sales", "Revenue"));
      assertEquals(script, ScriptTableRenamer.renameTable(script, table("Sales", false), "Revenue"),
                   "the worksheet is not the base");
   }

   static String[] otherMeanings() {
      return new String[] {
         "Sales = runQuery('X:Other'); Sales[1]['amount']",
         "var Sales = runQuery('X:Other'); Sales[1]['amount']",
         "let Sales; Sales[1]['amount']",
         "const Sales = f(), b = 1; Sales[1]['amount']",
         "var a = 1, Sales = runQuery('X:Other'); Sales[1]['amount']",
         "var a = 1,\n    Sales = data['amount'];\nSales[1]['amount']",
         "var a = f(1, 2), Sales; Sales[1]['amount']",
         "var a = {b: 1}, Sales; Sales[1]['amount']",
         "var a = function() { return 1; }, Sales; Sales[1]['amount']",
         "function f(Sales) { return Sales[1]['amount']; } f(runQuery('X:Other'))",
         "function f(a, Sales) { return Sales[1]['amount']; }",
         "var f = function(Sales) { return Sales[1]['amount']; }",
         "function f(a = 1, Sales = 2) { return Sales[1]['amount']; }",
         "function f({Sales}) { return Sales[1]['amount']; }",
         "function f(...Sales) { return Sales[1]['amount']; }",
         "var f = Sales => Sales[1]['amount']",
         "var f = (Sales) => Sales[1]['amount']",
         "var f = (a, {b: Sales}) => { return Sales[1]['amount']; }",
         "var o = {f(Sales) { return Sales[1]['amount']; }}",
         "var o = {'f'(Sales) { return Sales[1]['amount']; }}",
         "var o = {[f](Sales) { return Sales[1]['amount']; }}",
         "function Sales() { return []; } Sales[1]['amount']",
         "function* Sales() { } Sales[1]['amount']",
         "class Sales { } Sales[1]['amount']",
         "try { f(); } catch(Sales) { Sales[1]['amount'] }",
         "for(Sales in a) { Sales[1]['amount'] }",
         "for(var Sales in a) { Sales[1]['amount'] }",
         "for(Sales of a) { Sales[1]['amount'] }",
         "for(const Sales of a) { Sales[1]['amount'] }",
         "for(const [k, Sales] of a) { Sales[1]['amount'] }",
         "var o = {Sales: 5}; Sales[1]['amount']",
         "var o = {a: 1, Sales: 5}; Sales[1]['amount']",
         "var o = {Sales}; Sales[1]['amount']",
         "var o = {a, Sales}; Sales[1]['amount']",
         "var {Sales} = a; Sales[1]['amount']",
         "var {a: {b: Sales}} = a; Sales[1]['amount']",
         "var [a, Sales] = b; Sales[1]['amount']",
         "[a, Sales] = b; Sales[1]['amount']",
         "({Sales} = b); Sales[1]['amount']",
         "Sales += 1; Sales[1]['amount']",
         "Sales++; Sales[1]['amount']",
         "--Sales; Sales[1]['amount']",
         "Sales(1); Sales[1]['amount']",
         "Sales: for(;;) { break Sales; } Sales[1]['amount']",
         "with(a) { Sales[1]['amount'] }",
         "viewsheet['Sales'] = 1; viewsheet['Sales'][1]['amount']",
         "var Sales = runQuery('X:Other'); viewsheet['Sales'][1]['amount']",
         "viewsheet.Sales = 1; Sales[1]['amount']",
         "function Sales() { } viewsheet['Sales'][1]['amount']",
         "var worksheet = a; worksheet['Sales'][1]['amount']",
         "function f(worksheet) { return worksheet['Sales'][1]['amount']; }",
         "var viewsheet = a; viewsheet['Sales'][1]['amount'] + viewsheet.Sales[1].amount",
         "for(viewsheet of a) { viewsheet['Sales'][1]['amount'] }",
         "x => { } /Sales/; Sales[1]['amount']",
         "f\\u0061['Sales']", "worksheet['S\\u0061les'].length", "worksheet['\\Sales'].length",
         // the scanner reads these expressions as divisions
         "return /Sales/.test(a) + Sales[1]['amount']",
         "if(a) /Sales/.test(Sales[1]['amount'])",
         "a => /Sales/; Sales[1]['amount']",
         "Sales[1]['amount'",
         // no name at all
         "parameter.Sales", "parameter['Sales']", "data['Sales']", "field['Sales']", "a.Sales.length",
         "a?.Sales", "this.Sales", "'Sales'", "// Sales\n", "/* Sales */", "Sales2.length",
         "`Sales`", "/[/]Sales/.test(a)", "S\\u0061les2",
         // template text, and names bound inside an expression of a template string
         "`Sales ${x}`", "`${x} Sales ${y}`", "`\\${Sales[1]['amount']}`", "`${'Sales'}`",
         "`${a.Sales}`", "`${a?.Sales}`",
         "`${(Sales => Sales[1]['amount'])(x)}`",
         "`${function(Sales) { return Sales[1]['amount']; }}`",
         "`${(({Sales}) => Sales[1]['amount'])(x)}`",
         "`${(() => { var Sales = f(); return Sales[1]['amount']; })()}`",
         "`${(() => { let Sales = f(); return Sales[1]['amount']; })()}` + Sales.length",
         "`${(() => { try { f(); } catch(Sales) { return Sales[1]['amount']; } })()}`",
         "`${ {Sales: 1}.Sales }` + Sales[1]['amount']", "`${ {Sales}.Sales }` + Sales[1]['amount']",
         "`${Sales = 1}` + Sales[1]['amount']", "var Sales = 1; `${Sales[1]['amount']}`",
         "`${class Sales { }}` + Sales[1]['amount']",
      };
   }

   @ParameterizedTest
   @MethodSource("otherMeanings")
   void otherMeaningIsKept(String script) {
      assertEquals(script, renameTable(script, "Sales", "Revenue"));
      assertEquals(script, renameTable(script, "Sales", "Sales 2027"));
      assertEquals(script, renameColumn(script, "Sales", "amount", "money"));
      assertEquals(script, renameColumn(script, "Sales", "Sales", "money"));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "data", "table", "tablelens", "field", "value", "row", "col", "highlighted", "parameter",
      "event", "worksheet", "viewsheet", "thisViewsheet", "thisParameter", "title", "visible",
      "enabled", "format", "selectedObjects", "Math", "Date", "JSON", "runQuery"
   })
   void tableNamedLikeAScopeMember(String name) {
      String script = name + "[1]['amount']; " + name + "['amount'].length; f(" + name + ")";
      assertEquals(script, renameTable(script, name, "Revenue"));
      assertEquals(script, renameColumn(script, name, "amount", "money"));
      assertEquals("runQuery('W:Revenue')[1]['amount']",
                   renameTable("runQuery('W:" + name + "')[1]['amount']", name, "Revenue"));
   }

   @Test
   void nameTakenByTheViewsheet() {
      ScriptTableRenamer.Table table =
         new ScriptTableRenamer.Table("Sales", true, Set.of("Sales"), ScriptTableRenamerTest::query);
      // viewsheet['Sales'] is the assembly
      String kept = "Sales.visible; viewsheet['Sales'].visible; viewsheet.Sales[1]['amount']; ";
      assertEquals(kept + "worksheet['Revenue'].length",
                   ScriptTableRenamer.renameTable(kept + "worksheet['Sales'].length", table, "Revenue"));
      assertEquals(kept + "worksheet['Sales'][1]['money']",
                   ScriptTableRenamer.renameColumn(kept + "worksheet['Sales'][1]['amount']", table,
                                                   "amount", "money"));
   }

   @Test
   void newNameThatIsSomethingElse() {
      ScriptTableRenamer.Table table =
         new ScriptTableRenamer.Table("Sales", true, Set.of("Chart1"), ScriptTableRenamerTest::query);
      assertEquals("worksheet['Chart1'].length",
                   ScriptTableRenamer.renameTable("Sales.length", table, "Chart1"));
      assertEquals("worksheet['Chart1'].length",
                   ScriptTableRenamer.renameTable("viewsheet['Sales'].length", table, "Chart1"));
      assertEquals("viewsheet['data'].length", renameTable("Sales.length", "Sales", "data"));
      // the viewsheet returns the variable
      assertEquals("var b = 1; worksheet['b'].length",
                   renameTable("var b = 1; Sales.length", "Sales", "b"));
      assertEquals("viewsheet['class'].length", renameTable("Sales.length", "Sales", "class"));
      assertEquals("var viewsheet = a; worksheet['b c'].length",
                   renameTable("var viewsheet = a; Sales.length", "Sales", "b c"));
      assertEquals("var viewsheet = a, worksheet = b; Sales.length",
                   renameTable("var viewsheet = a, worksheet = b; Sales.length", "Sales", "b c"));
   }

   /**
    * The letters of a number or of the flags of a regular expression are no names.
    */
   @Test
   void tableNamedLikeAPartOfALiteral() {
      assertEquals("0x1F + 1e3 + 10n + tn.length", renameTable("0x1F + 1e3 + 10n + n.length", "n", "tn"));
      assertEquals("0x1F + tF.length", renameTable("0x1F + x1F.length", "x1F", "tF"));
      assertEquals("a.replace(/b/g, '') + t.length",
                   renameTable("a.replace(/b/g, '') + g.length", "g", "t"));
   }

   /**
    * The variable is known to hold the table where it is read.
    */
   @ParameterizedTest
   @ValueSource(strings = {
      "q = runQuery('W:Sales')\nq[1]['amount']",
      "q = runQuery('W:Sales') // a\nq[1]['amount']",
      "q = runQuery('W:Sales') /* a\n */ q[1]['amount']",
      "a = 1\nq = runQuery('W:Sales')\nq[1]['amount']",
      "f()\nq = runQuery('W:Sales')\nq[1]['amount']",
      "if(a) { b(); }\nq = runQuery('W:Sales'); q[1]['amount']",
      "if(a) { q = runQuery('W:Sales'); b = q[1]['amount']; }",
      "if(a) { return; } q = runQuery('W:Sales'); q[1]['amount']",
      "try { q = runQuery('W:Sales'); q[1]['amount'] } catch(e) { }",
      "for(var i = 1; i < 9; i++) { var q = runQuery('W:Sales'); b += q[i]['amount']; }",
      "for(var q = runQuery('W:Sales'), i = 1; i < q.length; i++) { b += q[i]['amount']; }",
      "function f() { var q = runQuery('W:Sales'); return q[1]['amount']; }",
      "var q = runQuery('W:Sales'); if(a) { for(;;) { b.map(x => q[x]['amount']); } }",
      "var q; if(a) { q = runQuery('W:Sales'); } if(q) { q[1]['amount'] }",
      "function f() { return q[1]['amount']; } var q = runQuery('W:Sales'); f()",
      "q = runQuery('W:Sales'); function f(i) { return q[i]['amount']; } f(1)",
      "var q = runQuery('W:Sales'); function f(i) { return q[i]['amount']; } f(1)",
      "function f() { var q = runQuery('W:Sales'); return q[1]['amount']; } f()",
   })
   void variableHoldsTheTable(String script) {
      assertEquals(script.replace("'amount'", "'money'"),
                   renameColumn(script, "Sales", "amount", "money"));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "Sales 2027", "2027", "it's", "say \"hi\"", "a\\b", "$1", "$0\\1", "a.b", "(a|b)*", "[x]",
      "${x}", "a`b", "\u00c4rzte 1", "a\nb", "a-b", "Sales'"
   })
   void newNameIsEscaped(String nname) {
      String single = nname.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n");
      String full = nname.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
      String template = nname.replace("\\", "\\\\").replace("`", "\\`").replace("${", "\\${")
         .replace("\n", "\\n");
      boolean plain = nname.equals("$1");
      String name = plain ? nname : "viewsheet['" + single + "']";
      assertEquals(name + ".length", renameTable("Sales.length", "Sales", nname));
      assertEquals("runQuery('W:" + single + "') + runQuery(\"W:" + full + "\") + runQuery(`W:" +
                      template + "`) + worksheet['" + single + "'] + worksheet[\"" + full + "\"]",
                   renameTable("runQuery('W:Sales') + runQuery(\"W:Sales\") + runQuery(`W:Sales`) " +
                                  "+ worksheet['Sales'] + worksheet[\"Sales\"]", "Sales", nname));
      assertEquals("Sales[1]['" + single + "'] + Sales[1][\"" + full + "\"] + Sales[1]" +
                      (plain ? "." + nname : "['" + single + "']"),
                   renameColumn("Sales[1]['amount'] + Sales[1][\"amount\"] + Sales[1].amount",
                                "Sales", "amount", nname));

      // and back
      String script = "runQuery('W:Sales') + worksheet[\"Sales\"][1]['amount']";
      assertEquals(script, renameTable(renameTable(script, "Sales", nname), nname, "Sales"));
      assertEquals(script, renameColumn(renameColumn(script, "Sales", "amount", nname), "Sales",
                                        nname, "amount"));
   }

   @Test
   void nameWithAColonIsQuoted() {
      String script = renameTable("runQuery('W:Sales')[1]['amount']", "Sales", "a:b");
      assertEquals("runQuery('W:\\'a:b\\'')[1]['amount']", script);
      assertEquals("runQuery('W:\\'a:b\\'')[1]['money']",
                   renameColumn(script, "a:b", "amount", "money"));
      assertEquals("runQuery('W:\\'c\\'')[1]['amount']", renameTable(script, "a:b", "c"));
   }

   @Test
   void nonAsciiName() {
      assertEquals("\u58f2\u4e0a.length + S\u00e4les2 + \u00dcS\u00e4les + a.S\u00e4les",
                   renameTable("S\u00e4les.length + S\u00e4les2 + \u00dcS\u00e4les + a.S\u00e4les",
                               "S\u00e4les", "\u58f2\u4e0a"));
      assertEquals("Sales[1].\u6570\u91cf", renameColumn("Sales[1].menge\u00df", "Sales",
                                                        "menge\u00df", "\u6570\u91cf"));
      assertEquals("$t.length + a$t + $t2 + $u", renameTable("$s.length + a$t + $t2 + $u", "$s", "$t"));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
      Sales[1]['amount']                                          | Sales[1]['money']
      Sales[1]["amount"]                                          | Sales[1]["money"]
      Sales[1].amount                                             | Sales[1].money
      Sales['amount'].length                                      | Sales['money'].length
      Sales.amount[1]                                             | Sales.money[1]
      Sales[Sales.length - 1]['amount']                           | Sales[Sales.length - 1]['money']
      Sales[a[i]]['amount']                                       | Sales[a[i]]['money']
      worksheet['Sales'][1]['amount']                             | worksheet['Sales'][1]['money']
      viewsheet['Sales'][1]['amount']                             | viewsheet['Sales'][1]['money']
      var q = Sales; q[1]['amount'] + Sales[1].amount             | var q = Sales; q[1]['money'] + Sales[1].money
      runQuery('W:Sales')[1]['amount']                            | runQuery('W:Sales')[1]['money']
      runQuery('W:Sales', [['amount', 1]])[1]['amount']           | runQuery('W:Sales', [['amount', 1]])[1]['money']
      q = runQuery('W:Sales'); q[i]['amount']                     | q = runQuery('W:Sales'); q[i]['money']
      var q = runQuery('W:Sales'); q[i]['amount']                 | var q = runQuery('W:Sales'); q[i]['money']
      const a = 1, q = runQuery('W:Sales'); q[i]['amount']        | const a = 1, q = runQuery('W:Sales'); q[i]['money']
      var q = XUtil.runQuery('W:Sales'); q[1]['amount']           | var q = XUtil.runQuery('W:Sales'); q[1]['money']
      var q = runQuery('W:Sales'); q[1]['amount'] + {amount: 4}   | var q = runQuery('W:Sales'); q[1]['money'] + {amount: 4}
      `${Sales[1]['amount']} ['amount']`                          | `${Sales[1]['money']} ['amount']`
      `amount ${Sales[1].amount}`                                 | `amount ${Sales[1].money}`
      `${Sales[1][`amount`]}`                                     | `${Sales[1][`money`]}`
      var q = Sales; `${q[1]['amount']}`                          | var q = Sales; `${q[1]['money']}`
      Sales[1]['amount'] + data[1]['amount']                      | Sales[1]['money'] + data[1]['amount']
      Sales[1]['amount'] + 'Sales.amount'                         | Sales[1]['money'] + 'Sales.amount'
      var Sales = runQuery('W:Sales'); Sales[1]['amount']         | var Sales = runQuery('W:Sales'); Sales[1]['money']
      """)
   void columnReference(String script, String expected) {
      assertEquals(expected, renameColumn(script, "Sales", "amount", "money"));
   }

   @Test
   void templateWithALineComment() {
      assertEquals("`${// }\nRevenue.length} Sales`",
                   renameTable("`${// }\nSales.length} Sales`", "Sales", "Revenue"));
   }

   /**
    * A column read from the table with groups or a condition (<code>T['col@group:value?cond']</code>),
    * or from a sub-table of its rows (<code>T['*']['col']</code>).
    */
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
      Sales['amount@region:E']                           | Sales['money@region:E']
      Sales["amount@region:E"]                           | Sales["money@region:E"]
      Sales[`amount@region:E`]                           | Sales[`money@region:E`]
      Sales['amount@region:E;qty:1']                     | Sales['money@region:E;qty:1']
      Sales['amount?qty > 1']                            | Sales['money?qty > 1']
      Sales['amount@region:E?qty > 1']                   | Sales['money@region:E?qty > 1']
      Sales['amount@region:*']                           | Sales['money@region:*']
      Sales['amount @ region : E']                       | Sales['money @ region : E']
      Sales['amount@region:amount']                      | Sales['money@region:amount']
      Sales['amount?amount > 1']                         | Sales['money?amount > 1']
      Sales['amount@$cell1:1']                           | Sales['money@$cell1:1']
      Sales['qty@amount:10']                             | Sales['qty@money:10']
      Sales['qty@region:E;amount:10']                    | Sales['qty@region:E;money:10']
      Sales['qty@ amount :10']                           | Sales['qty@ money :10']
      Sales['amount@amount:10']                          | Sales['money@money:10']
      Sales['am\\\\ount@region:E']                       | Sales['money@region:E']
      Sales['*']['amount']                               | Sales['*']['money']
      Sales['*'].amount                                  | Sales['*'].money
      Sales['*@region:E']['amount']                      | Sales['*@region:E']['money']
      Sales['*?qty > 1']['amount@region:E']              | Sales['*?qty > 1']['money@region:E']
      Sales['*@amount:10'].length                        | Sales['*@money:10'].length
      Sales['*'][1]['amount']                            | Sales['*'][1]['money']
      Sales['*'][1].amount                               | Sales['*'][1].money
      Sales['*']['*']['amount']                          | Sales['*']['*']['money']
      worksheet['Sales']['amount@region:E']              | worksheet['Sales']['money@region:E']
      viewsheet['Sales']['*']['amount']                  | viewsheet['Sales']['*']['money']
      runQuery('W:Sales')['amount@region:E']             | runQuery('W:Sales')['money@region:E']
      var q = Sales; q['amount@region:E']                | var q = Sales; q['money@region:E']
      var q = runQuery('W:Sales'); q['*']['amount']      | var q = runQuery('W:Sales'); q['*']['money']
      `${Sales['amount@region:E']}`                      | `${Sales['money@region:E']}`
      """)
   void columnInACellRange(String script, String expected) {
      assertEquals(expected, renameColumn(script, "Sales", "amount", "money"));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "Sales['amount2@region:E']", "Sales['amount\\\\@x']", "Sales['am\\\\:ount@region:E']",
      "Sales['=amount * 2']", "Sales['{Sum(amount)}']", "Sales['amount2?amount > 1']",
      "Sales['qty@region:amount']", "Sales['qty@$cell1:amount']", "Sales['qty@amount2:1']",
      // the column ends at the first @, even after a ?
      "Sales['amount?qty > 1@region:E']",
      // not a sub-table: the name must start with the *
      "Sales[' *']['amount']",
      // a row reads the column by its name
      "Sales[1]['amount@region:E']", "Sales['*'][1]['amount@region:E']",
      // a group without a value is no cell range
      "Sales['amount@region']",
      // written with other escapes than the ones that are written back
      "Sales['amount@region:\\u0045']",
      "data['amount@region:E']", "Other['amount@region:E']", "Other['*']['amount']",
      "f(Sales)['*']['amount']",
   })
   void otherCellRangeIsKept(String script) {
      assertEquals(script, renameColumn(script, "Sales", "amount", "money"));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
      Sales['amount@region:E']                  | Sales['amount@area:E']
      Sales['amount@qty:1;region:E']            | Sales['amount@qty:1;area:E']
      Sales['amount@ region :E?region == 1']    | Sales['amount@ area :E?region == 1']
      Sales['*@region:E']['amount']             | Sales['*@area:E']['amount']
      Sales['amount@regional:E']                | Sales['amount@regional:E']
      Sales['amount@qty:region']                | Sales['amount@qty:region']
      Sales['amount?region == 1']               | Sales['amount?region == 1']
      Sales[1]['amount@region:E']               | Sales[1]['amount@region:E']
      """)
   void groupColumnInACellRange(String script, String expected) {
      assertEquals(expected, renameColumn(script, "Sales", "region", "area"));
   }

   /**
    * A character that is a part of a cell range is escaped in the new name of a column that is
    * read from the table. A row reads the column by its name.
    */
   @ParameterizedTest
   @ValueSource(strings = { "a@b", "a?b", "a:b", "a;b", "a\\b", "a^_^b", "a b", "it's", "a.b" })
   void newNameIsEscapedInACellRange(String nname) {
      String spec = nname.replaceAll("([@?:;\\\\^])", "\\\\$1");
      String single = spec.replace("\\", "\\\\").replace("'", "\\'");
      String name = nname.replace("\\", "\\\\").replace("'", "\\'");
      String script = "Sales['amount@region:E'] + Sales['amount'] + Sales.amount + " +
         "Sales['qty@amount:1'] + Sales[1]['amount']";
      String renamed = renameColumn(script, "Sales", "amount", nname);
      assertEquals("Sales['" + single + "@region:E'] + Sales['" + single + "'] + Sales['" + single +
                      "'] + Sales['qty@" + single + ":1'] + Sales[1]['" + name + "']", renamed);
      // and back
      assertEquals(script.replace("Sales.amount", "Sales['amount']"),
                   renameColumn(renamed, "Sales", nname, "amount"));
   }

   /**
    * A new name that a cell range reads as something else keeps the old name there.
    */
   @ParameterizedTest
   @ValueSource(strings = { "*", "*a", "=a", "{a}", "[a]", " a", "a ", "" })
   void newNameThatIsNoColumnInACellRange(String nname) {
      String script = "Sales['amount@region:E'] + Sales['amount'] + Sales.amount + Sales['*'].amount";
      assertEquals(script, renameColumn(script, "Sales", "amount", nname));
   }

   /**
    * An old name that a cell range writes with <code>^_^</code> or an escape, a group value with
    * an escaped <code>;</code>, comments around a sub-table and a function called in a template
    * string after the query is assigned.
    */
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
      Sales['a^_^b@region:E']                          | a:b    | c     | Sales['c@region:E']
      Sales['a\\\\:b@region:E']                        | a:b    | c     | Sales['c@region:E']
      Sales['a\\\\@b@region:E']                        | a@b    | c     | Sales['c@region:E']
      Sales['amount@region:E\\\\;F;qty:1']             | amount | money | Sales['money@region:E\\\\;F;qty:1']
      Sales['amount@region:E\\\\;F;qty:1']             | qty    | q2    | Sales['amount@region:E\\\\;F;q2:1']
      Sales['amount@region:E\\\\;F;qty:1']             | F;qty  | zz    | Sales['amount@region:E\\\\;F;qty:1']
      Sales /* x */ ['*'] /* y */ ['amount']           | amount | money | Sales /* x */ ['*'] /* y */ ['money']
      `${Sales['*@region:E'][0]['amount']}`            | amount | money | `${Sales['*@region:E'][0]['money']}`
      q = runQuery('W:Sales'); `${f()}`; function f() { return q[1]['amount']; } | amount | money | q = runQuery('W:Sales'); `${f()}`; function f() { return q[1]['money']; }
      """)
   void escapedNameInACellRange(String script, String oname, String nname, String expected) {
      assertEquals(expected, renameColumn(script, "Sales", oname, nname));
   }

   @Test
   void columnOfAQueryOverSeveralLines() {
      String script = "var q = runQuery('W:Sales')\nvar p = runQuery('X:Sales')\n" +
         "var t = 0\nfor(var i = 1; i < q.length; i++) {\n   t += q[i]['amount'] + p[i]['amount']\n}";
      assertEquals(script.replace("q[i]['amount']", "q[i]['money']"),
                   renameColumn(script, "Sales", "amount", "money"));
      assertEquals(script.replace("q[i]['amount']", "q[i]['money']"),
                   ScriptTableRenamer.renameColumn(script, table("Sales", false), "amount", "money"));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "data['amount'].length", "data[1]['amount']", "table[1]['amount']", "field['amount']",
      "toList(data['amount']).length", "parameter.amount", "Chart1.data[1]['amount']",
      "var amount = 5; amount.toFixed(1)", "Other[1]['amount']", "worksheet['Other'][1]['amount']",
      "q = runQuery('X:Sales'); q[1]['amount']", "runQuery('W:amount').length",
      "runQuery('W:Other')[1]['amount']", "Sales[1]['amount2']", "Sales.amount()",
      "Sales[1]['qty']['amount']", "f(Sales)['amount']", "// Sales[1]['amount']", "q[1]['amount']",
      // the variable is something else somewhere in the script
      "var q = runQuery('W:Sales'); q = runQuery('X:Other'); q[1]['amount']",
      "var q = runQuery('W:Sales'); function f(q) { return q[1]['amount']; } f(runQuery('X:Other'))",
      "var q = runQuery('W:Sales'); var f = q => q[1]['amount']",
      "var q = runQuery('W:Sales'); try { } catch(q) { q[1]['amount'] }",
      "var q = runQuery('W:Sales'); for(q in a) { q[1]['amount'] }",
      "var q = runQuery('W:Sales'); for(var q of a) { q[1]['amount'] }",
      "var q = runQuery('W:Sales'); var o = {q: 1}; q[1]['amount']",
      "var q = runQuery('W:Sales'); [q] = a; q[1]['amount']",
      "var q = runQuery('W:Sales').length; q[1]['amount']",
      "var q = runQuery('W:Sales')\n[1]; q[1]['amount']",
      "var q = a || runQuery('W:Sales'); q[1]['amount']",
      "var q = runQuery('W:Sales') || a; q[1]['amount']",
      // otherwise the variable is what another script set it to
      "if(a) { q = runQuery('W:Sales'); } q[1]['amount']",
      "if(a)\n   q = runQuery('W:Sales');\nq[1]['amount']",
      "if(a) b = 1\nelse\n   q = runQuery('W:Sales')\nq[1]['amount']",
      "for(;a;) { q = runQuery('W:Sales'); } q[1]['amount']",
      "for(var i = 0; i < a; i++) q = runQuery('W:Sales');\nq[1]['amount']",
      "while(a)\n   q = runQuery('W:Sales');\nq[1]['amount']",
      "do\n   q = runQuery('W:Sales')\nwhile(q[1]['amount'])",
      "for(x of a) { q = runQuery('W:Sales'); }\nq[1]['amount']",
      "switch(a) { case 1: q = runQuery('W:Sales'); }\nq[1]['amount']",
      "switch(a) { case 1:\n b(); q = runQuery('W:Sales'); break; default: q[1]['amount']; }",
      "try { a(); q = runQuery('W:Sales'); } catch(e) { } q[1]['amount']",
      "try { a(); q = runQuery('W:Sales'); } catch(e) { q[1]['amount']; }",
      "try { a(); q = runQuery('W:Sales'); } finally { q[1]['amount']; }",
      "a && (q = runQuery('W:Sales')); q[1]['amount']",
      "a || (q = runQuery('W:Sales')); q[1]['amount']",
      "a ? q = runQuery('W:Sales') : 0; q[1]['amount']",
      "a ? 0 :\n   q = runQuery('W:Sales');\nq[1]['amount']",
      "q ??= runQuery('W:Sales'); q[1]['amount']",
      "function f() { q = runQuery('W:Sales'); } q[1]['amount']",
      "function f() { var q = runQuery('W:Sales'); } q[1]['amount']",
      "a.forEach(x => { q = runQuery('W:Sales'); }); q[1]['amount']",
      "a.forEach(x =>\n   q = runQuery('W:Sales'));\nq[1]['amount']",
      "var f = function() { if(a) { return; } q = runQuery('W:Sales'); }; f(); q[1]['amount']",
      "if(a) { var q = runQuery('W:Sales'); } q[1]['amount']",
      "if(a) for(var q = runQuery('W:Sales'); b; ) { } q[1]['amount']",
      "{ let q = runQuery('W:Sales'); } q[1]['amount']",
      // read before the assignment
      "a = q[1]['amount']; q = runQuery('W:Sales')",
      "for(;a;) { q[1]['amount']; q = runQuery('W:Sales'); }",
      "f(); q = runQuery('W:Sales'); function f() { return q[1]['amount']; }",
      "a.map(f); q = runQuery('W:Sales'); function f() { if(b) { return q[1]['amount']; } }",
      "`${f()}`; q = runQuery('W:Sales'); function f() { return q[1]['amount']; }",
      "var x = `${f()}`; q = runQuery('W:Sales'); function f() { return q[1]['amount']; }",
      "tag`${f()}`; q = runQuery('W:Sales'); function f() { return q[1]['amount']; }",
      // a parameter or an assignment inside an expression of a template string
      "`${(q => q[1]['amount'])(Sales)}`",
      "`${q = Sales}`; q[1]['amount']",
      // a line break doesn't end these statements
      "var q = runQuery('W:Sales')\n.x; q[1]['amount']",
      "var q = runQuery('W:Sales')\nin a; q[1]['amount']",
      "var q = runQuery('W:Sales') q[1]['amount']",
      // the query is something else
      "var runQuery = f; runQuery('W:Sales')[1]['amount']",
      "function runQuery(a) { return b; } q = runQuery('W:Sales'); q[1]['amount']",
      "data = runQuery('W:Sales'); data[1]['amount']",
      "o.q = runQuery('W:Sales'); q[1]['amount']",
   })
   void otherColumnIsKept(String script) {
      assertEquals(script, renameColumn(script, "Sales", "amount", "money"));
   }

   @Test
   void columnOfATableOutsideTheBase() {
      for(String script : new String[] { "Sales[1]['amount']", "worksheet['Sales'][1]['amount']",
                                         "viewsheet['Sales'][1]['amount']" })
      {
         assertEquals(script, ScriptTableRenamer.renameColumn(script, table("Sales", false),
                                                              "amount", "money"));
      }
   }

   @Test
   void rowAndColumnCountsAreNoColumns() {
      String script = "Sales.length + Sales['length'] + Sales.size + Sales[1].length";
      assertEquals(script, renameColumn(script, "Sales", "length", "len"));
      assertEquals(script + " + Sales[1].width",
                   renameColumn(script + " + Sales[1].size", "Sales", "size", "width"));
   }

   @Test
   void assignedNames() {
      assertEquals(Set.of("a", "b", "c", "f", "d", "e", "g"), ScriptTableRenamer.getAssignedNames(
         "a = 1; var b, c = Sales; function f(p) { return p; } var {d, x: [e]} = o; " +
            "Chart1.visible = false; viewsheet['g'] = 2; h == 3; k({m: 1})").stream()
         .filter(name -> !"x".equals(name)).collect(java.util.stream.Collectors.toSet()));
      assertEquals(Set.of(), ScriptTableRenamer.getAssignedNames(null));
      assertEquals(Set.of(), ScriptTableRenamer.getAssignedNames(""));
   }

   @Test
   void emptyScript() {
      for(String script : new String[] { null, "", " ", "\n", "/*", "//", "'", "`", "`${", "/", ")", "}" }) {
         assertEquals(script, renameTable(script, "Sales", "Revenue"));
         assertEquals(script, renameColumn(script, "Sales", "amount", "money"));
         assertEquals(script, renameTable(script == null ? null : script + "\\", "Sales", "Revenue") ==
            null ? null : script);
      }
   }

   // nothing may take time that grows with the square of the length
   @ParameterizedTest
   @ValueSource(strings = {
      "var q = runQuery('W:Sales'); t = q[1]['amount'] + Sales[1]['amount'];\n", "(", "[", "{", "`${",
      "var a = (b, ", "((a) => ", "a, ", "a\n", "/* ", "'", "x.", "f(a)(", "var ", "Sales ", "\\",
      "/", "Sales[", "runQuery(", "{a: ", "[a] = "
   })
   void veryLongScript(String part) {
      String script = part.repeat(2_000_000 / part.length());
      assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
         renameTable(script, "Sales", "Revenue");
         renameColumn(script + " Sales", "Sales", "amount", "money");
         ScriptTableRenamer.getAssignedNames(script);
      });
   }

   private static String renameTable(String script, String oname, String nname) {
      return ScriptTableRenamer.renameTable(script, table(oname, true), nname);
   }

   private static String renameColumn(String script, String table, String oname, String nname) {
      return ScriptTableRenamer.renameColumn(script, table(table, true), oname, nname);
   }

   private static ScriptTableRenamer.Table table(String name, boolean base) {
      return new ScriptTableRenamer.Table(name, base, Set.of(), ScriptTableRenamerTest::query);
   }

   // as the name of an asset is read: a name that holds the separator is quoted
   private static String query(String text) {
      if(!text.startsWith("W:")) {
         return null;
      }

      String name = text.substring(2);
      boolean quoted = name.length() > 1 && (name.startsWith("'") || name.startsWith("\"")) &&
         name.charAt(0) == name.charAt(name.length() - 1);
      return quoted ? name.substring(1, name.length() - 1) : name.split(":")[0];
   }
}
