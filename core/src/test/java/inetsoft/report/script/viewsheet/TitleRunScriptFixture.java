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
package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.RuntimeViewsheetExtension;
import inetsoft.uql.XCondition;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A chart with a rich title in an open dashboard, whose scripts the sandbox runs.
 */
public class TitleRunScriptFixture {
   public static final String CHART = "Chart1";
   public static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   // the field Chart1 colours by, and one of its values
   public static final String FIELD = "Region";
   public static final String EAST = "USA East";

   public TitleRunScriptFixture(RuntimeViewsheetExtension composer) {
      this.composer = composer;
   }

   public static RuntimeViewsheetExtension open(boolean viewer) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(viewer);
      return new RuntimeViewsheetExtension(event);
   }

   /**
    * Marks the chart modern and gives it the title.
    */
   public ChartVSAssemblyInfo use(RichTitle title) {
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      info.setRichTitle(title);
      assertTrue(info.isRichTitleActive(), "premise: the rich title is active");
      return info;
   }

   /**
    * A 3 by 3 title: "title" and "amount" in (0, 0), nothing in (0, 1), "symbol1" and "badge1"
    * in (1, 0) over two columns, "label" in a box in (1, 2), "info1" and "legend1" in (2, 0),
    * "delta", hidden while it has no driver value, in (2, 1) and "progress1", at 62%, in (2, 2).
    */
   public static RichTitle all() {
      RichTitle title = new RichTitle();

      for(int i = 0; i < 3; i++) {
         title.getColumns().add(new TitleColumn(
            i == 0 ? TitleColumn.Width.FILL : TitleColumn.Width.AUTO, TitleColumn.Align.START));
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      TextRun amount = named(new TextRun("r1", "=4820000"), "amount");
      amount.setFormat(new XFormatInfo("DecimalFormat", "$#,##0"));
      amount.setNullText("n/a");
      amount.setForeground(RunColor.fixed(new Color(0x112233)));
      cell(title, 0, 0, new TextRun("title", "Revenue"), amount);
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.AUTO);
      symbol.setDriver("=0.1");
      cell(title, 1, 0, symbol, badge()).setColSpan(2);
      cell(title, 1, 2, named(new TextRun("r4", "Label"), "label")).setBox(greyBox());
      SymbolRun info = named(new SymbolRun("r5", SymbolShape.INFO), "info1");
      info.setTooltipValue("About");
      cell(title, 2, 0, info, new KeyRun("r6"));
      TextRun delta = named(new TextRun("r7", "vs Q2"), "delta");
      delta.setDriver("=null");
      delta.setHideWhenEmpty(true);
      cell(title, 2, 1, delta);
      ProgressRun bar = new ProgressRun("r8", "=62", "=100");
      bar.setNullText("no quota");
      cell(title, 2, 2, bar);
      return title;
   }

   private static BadgeRun badge() {
      BadgeRun badge = new BadgeRun("r3", "12.4%");
      badge.setDriver("=0.124");
      badge.setLeading(SymbolShape.AUTO);
      badge.setPolarity(Polarity.HIGHER_BETTER);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      return badge;
   }

   private static CellBox greyBox() {
      CellBox box = new CellBox();
      box.setBackground(RunColor.fixed(new Color(0xeeeeee)));
      box.setRadius(4);
      return box;
   }

   public static <T extends TitleRun> T named(T run, String name) {
      run.setName(name);
      return run;
   }

   /**
    * A title of one cell with the runs.
    */
   public static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      cell(title, 0, 0, runs);
      return title;
   }

   public static TitleCell cell(RichTitle title, int row, int col, TitleRun... runs) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().addAll(java.util.List.of(runs));
      title.getCells().add(cell);
      return cell;
   }

   /**
    * A rule named Hot, red, for a driver over the limit.
    */
   public static RunHighlightGroup hot(double limit) {
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit);
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      return group;
   }

   public void script(String script) {
      info().setScript(script);
      info().setScriptEnabled(true);
   }

   /**
    * Runs the chart's view with the script, which must not fail.
    */
   public void run(String script) throws Exception {
      script(script);
      view();
   }

   public void view() throws Exception {
      view(CHART);
   }

   public void view(String name) throws Exception {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      box().executeView(name, true);
      java.util.List<Exception> failures = WorksheetService.ASSET_EXCEPTIONS.get();
      WorksheetService.ASSET_EXCEPTIONS.remove();
      assertTrue(failures == null || failures.isEmpty(), "the script failed: " + failures);
   }

   /**
    * Evaluates an expression in the chart's scope.
    */
   public Object eval(String expression) throws Exception {
      return box().getScope().execute(expression, CHART);
   }

   /**
    * What the title draws for each run ID; a run that isn't drawn has no entry.
    */
   public Map<String, RunContent> content() {
      return content(false);
   }

   public Map<String, RunContent> content(boolean dark) {
      ChartVSAssemblyInfo info = info();
      assertNotNull(info.resolveRichTitle(1000, dark), "the title still resolves");
      return RichTitleResolver.content(
         info.getRuntimeRichTitle(),
         info.getFormatInfo().getFormat(ChartVSAssemblyInfo.TITLEPATH, false), dark,
         info.getSeriesColors(), info.getKeyEntries(), false, info.getRunTranslator());
   }

   public String text(String id) {
      RunContent content = content().get(id);
      return content == null ? null : content.getText();
   }

   public TextVSAssembly addText(String name, String script) {
      TextVSAssembly text = new TextVSAssembly(vs(), name);
      text.getVSAssemblyInfo().setScript(script);
      text.getVSAssemblyInfo().setScriptEnabled(true);
      vs().addAssembly(text);
      return text;
   }

   public static String xml(VSAssembly assembly) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      assembly.writeXML(writer);
      writer.flush();
      return buffer.toString();
   }

   /**
    * Asserts that two saved charts are the same, their scripts aside.
    */
   public static void assertSameXml(String expected, String actual) {
      String[] xml = { withoutScript(expected), withoutScript(actual) };
      int at = Arrays.mismatch(xml[0].getBytes(StandardCharsets.UTF_8),
                               xml[1].getBytes(StandardCharsets.UTF_8));
      assertEquals(-1, at, () -> "the XML differs at " + xml[1].substring(
         Math.max(0, at - 80), Math.min(xml[1].length(), at + 80)));
   }

   private static String withoutScript(String xml) {
      return xml.replaceAll("(?s)<script>.*?</script>", "")
         .replaceAll("scriptEnabled=\"\\w+\"", "");
   }

   /**
    * Gives a KPI card its data as if its query had just read it.
    */
   public void cardData(String name, KpiCardData data) {
      ((DataMap) ReflectionTestUtils.getField(box(), "dmap")).put(name, data, DataMap.CARD);
      ((TextVSAssemblyInfo) vs().getAssembly(name).getInfo()).setCardData(data);
   }

   public ViewsheetSandbox box() {
      return rvs().getViewsheetSandbox().orElseThrow();
   }

   public RuntimeViewsheet rvs() {
      return composer.getRuntimeViewsheet();
   }

   public Viewsheet vs() {
      return rvs().getViewsheet();
   }

   public ChartVSAssembly chart() {
      return (ChartVSAssembly) vs().getAssembly(CHART);
   }

   public ChartVSAssemblyInfo info() {
      return (ChartVSAssemblyInfo) chart().getVSAssemblyInfo();
   }

   private final RuntimeViewsheetExtension composer;
}
