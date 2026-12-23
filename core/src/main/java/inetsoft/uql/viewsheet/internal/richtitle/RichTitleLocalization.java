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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Catalog;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;

import java.io.Serializable;
import java.util.*;
import java.util.function.Predicate;

/**
 * The text-ID children of a rich title, their translation and the Localization pane rows.
 */
public final class RichTitleLocalization {
   private RichTitleLocalization() {
   }

   /**
    * The ID of the run that stands for the whole title.
    */
   public static final String TITLE_RUN_ID = "title";

   /**
    * The text-ID child of the whole title.
    */
   public static final String TITLE = "Title";

   /**
    * The text-ID child of the spoken sentence.
    */
   public static final String SPOKEN_SENTENCE = "SpokenSentence";

   /**
    * What the children of a footer start with, before the child as in a title.
    */
   public static final String FOOTER = "Footer.";

   /**
    * One Localization pane row.
    */
   public record Row(String child, String label, String seed) implements Serializable {
   }

   /**
    * @return the child of the run's text.
    */
   public static String runChild(TitleRun run) {
      return TITLE_RUN_ID.equals(run.getId()) ? TITLE : "Run." + run.getId();
   }

   /**
    * @return the child of the run's no-data text.
    */
   public static String nullTextChild(TitleRun run) {
      return "NullText." + run.getId();
   }

   /**
    * @return the child of the run's info tooltip.
    */
   public static String infoChild(TitleRun run) {
      return "Info." + run.getId();
   }

   /**
    * @return the child of the run's rule name, or null when the name can't be a key part.
    */
   public static String ruleChild(TitleRun run, String ruleName) {
      return ruleChild(run.getId(), ruleName);
   }

   /**
    * @return the child of a rule name owned by a run or a box, or null when it can't be a key
    * part.
    */
   public static String ruleChild(String ownerId, String ruleName) {
      if(ownerId == null || ruleName == null || ruleName.contains(SEPARATOR)) {
         return null;
      }

      return "Rule." + ownerId + "." + ruleName;
   }

   /**
    * @return true if the child belongs to a run or to the spoken sentence.
    */
   public static boolean isRunChild(String child) {
      return child != null && (child.startsWith("Run.") || child.startsWith("NullText.") ||
         child.startsWith("Rule.") || child.startsWith("Info.") || SPOKEN_SENTENCE.equals(child));
   }

   /**
    * @return true if the design value is neither a script, a variable nor a formula with one.
    */
   public static boolean isLiteral(String designValue) {
      return designValue != null && !VSUtil.isScriptValue(designValue) &&
         !VSUtil.isVariableValue(designValue) && !VSUtil.containsVariableFormula(designValue);
   }

   /**
    * @return true if the name is one of the stored product rule words.
    */
   public static boolean isSeededRuleName(String name) {
      return "Better".equals(name) || "Worse".equals(name);
   }

   /**
    * @return the translation of the run's literal text while nothing has written it, or null.
    */
   public static String translatedText(TextRun run, RunTranslator tr) {
      if(!unwritten(run.getValue().getDValue(), run.getValue().getRuntimeValue(true))) {
         return null;
      }

      return tr.translate(runChild(run));
   }

   /**
    * @return the text a script set, else the translated no-data text, else the run's own.
    */
   public static String nullText(TextRun run, RunTranslator tr) {
      if(run.isScripted(TitleProperty.NULL_TEXT)) {
         return run.getNullText();
      }

      String text = tr.translate(nullTextChild(run));
      return text != null ? text : run.getNullText();
   }

   /**
    * @return the text a script set, else the bar's translated missing text, else its own.
    */
   public static String nullText(ProgressRun run, RunTranslator tr) {
      if(run.isScripted(TitleProperty.NULL_TEXT)) {
         return run.getNullText();
      }

      String text = tr.translate(nullTextChild(run));
      return text != null ? text : run.getNullText();
   }

   /**
    * @return the info tooltip, translated while it is literal and unwritten.
    */
   public static String tooltipText(SymbolRun run, RunTranslator tr) {
      if(run.getTooltip() != null &&
         unwritten(run.getTooltipValue(), run.getTooltip().getRuntimeValue(true)))
      {
         String text = tr.translate(infoChild(run));

         if(text != null) {
            return text;
         }
      }

      return run.getTooltipText();
   }

   /**
    * @return the spoken sentence, translated while it is literal and unwritten.
    */
   public static String altText(RichTitle rt, RunTranslator tr) {
      if(rt.getAltText() != null &&
         unwritten(rt.getAltTextValue(), rt.getAltText().getRuntimeValue(true)))
      {
         String text = tr.translate(SPOKEN_SENTENCE);

         if(text != null) {
            return text;
         }
      }

      return rt.getAltTextText();
   }

   /**
    * @return the rule name as shown: a seeded name through the catalog, another through the
    * translator, else the name.
    */
   public static String ruleWord(TitleRun run, String name, RunTranslator tr) {
      if(name == null || name.isEmpty()) {
         return name;
      }

      if(isSeededRuleName(name)) {
         return Catalog.getCatalog().getString(name);
      }

      String child = ruleChild(run, name);
      String text = child == null ? null : tr.translate(child);
      return text != null ? text : name;
   }

   /**
    * @return the box's rule name as shown: a seeded name through the catalog, another through
    * the translator, else the name; a box without an ID has no translation.
    */
   public static String boxRuleWord(CellBox box, String name, RunTranslator tr) {
      if(name == null || name.isEmpty()) {
         return name;
      }

      if(isSeededRuleName(name)) {
         return Catalog.getCatalog().getString(name);
      }

      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      String child = ruleChild(box == null ? null : box.getId(), name);
      String text = child == null ? null : translator.translate(child);
      return text != null ? text : name;
   }

   /**
    * @return the badge's matched state word as shown, or null.
    */
   public static String stateWord(BadgeRun badge, RunTranslator tr) {
      String word = badge.stateWord();
      return word == null ? null : ruleWord(badge, word, tr);
   }

   /**
    * @return the Localization pane rows of the title, in reading order.
    */
   public static List<Row> rows(RichTitle rt) {
      List<Row> rows = new ArrayList<>();

      if(rt == null) {
         return rows;
      }

      Catalog catalog = Catalog.getCatalog();
      List<TitleCell> cells = new ArrayList<>(rt.getCells());
      cells.sort(Comparator.comparingInt(TitleCell::getRow).thenComparingInt(TitleCell::getCol));

      for(TitleCell cell : cells) {
         if(!rt.isInGrid(cell)) {
            continue;
         }

         StringBuilder before = new StringBuilder();

         for(TitleRun run : cell.getRuns()) {
            if(run instanceof TextRun) {
               addTextRows((TextRun) run, catalog, rows);
               String design = ((TextRun) run).getValue().getDValue();
               before.append(' ').append(design == null ? "" : design);
            }
            else if(run instanceof ProgressRun) {
               // a bar draws no text; only its missing text is translated
               String nullText = ((ProgressRun) run).getNullText();
               String text = oneLine(nullText);

               if(!text.isEmpty() && !TextRun.DEFAULT_NULL_TEXT.equals(nullText)) {
                  rows.add(new Row(nullTextChild(run),
                                   catalog.getString("Title no-data text") + ": " + text, text));
               }
            }
            else if(run instanceof SymbolRun) {
               SymbolRun symbol = (SymbolRun) run;

               if(symbol.getShape() == SymbolShape.INFO) {
                  String tip = oneLine(symbol.getTooltipValue());

                  if(isLiteral(symbol.getTooltipValue()) && !tip.isEmpty()) {
                     String label = oneLine(before.toString());
                     rows.add(new Row(infoChild(run), catalog.getString("Title info") + ": " +
                                      (label.isEmpty() ? catalog.getString("Info") : label), tip));
                  }

                  before.setLength(0);
               }
            }
         }

         addBoxRows(cell.getBox(), catalog, rows);
      }

      String sentence = rt.getAltTextValue();

      if(isLiteral(sentence) && !oneLine(sentence).isEmpty()) {
         rows.add(new Row(SPOKEN_SENTENCE, catalog.getString("Title screen reader text"),
                          oneLine(sentence)));
      }

      return rows;
   }

   /**
    * @return the Localization pane rows of a chart's footer, in reading order.
    */
   public static List<Row> footerRows(RichTitle footer) {
      String label = Catalog.getCatalog().getString("Footer") + ": ";
      return rows(footer).stream()
         .map(row -> new Row(FOOTER + row.child(), label + row.label(), row.seed())).toList();
   }

   private static void addBoxRows(CellBox box, Catalog catalog, List<Row> rows) {
      if(box == null || box.getId() == null || !box.hasRules()) {
         return;
      }

      for(String name : box.getHighlightGroup().getNames()) {
         String child = ruleChild(box.getId(), name);

         if(!isSeededRuleName(name) && child != null) {
            String line = oneLine(name);
            rows.add(new Row(child, catalog.getString("Title box rule") + ": " + line, line));
         }
      }
   }

   private static void addTextRows(TextRun run, Catalog catalog, List<Row> rows) {
      String design = run.getValue().getDValue();
      String text = oneLine(design);

      if(!TITLE_RUN_ID.equals(run.getId()) && isLiteral(design) && !text.isEmpty()) {
         rows.add(new Row(runChild(run), catalog.getString("Title") + ": " + text, text));
      }

      String nullText = oneLine(run.getNullText());

      if(!nullText.isEmpty() && !TextRun.DEFAULT_NULL_TEXT.equals(run.getNullText())) {
         rows.add(new Row(nullTextChild(run),
                          catalog.getString("Title no-data text") + ": " + nullText, nullText));
      }

      if(run instanceof BadgeRun) {
         BadgeRun badge = (BadgeRun) run;

         if((badge.isShowStateWord() || badge.getPolarity() != null) &&
            badge.getHighlightGroup() != null)
         {
            for(String name : badge.getHighlightGroup().getNames()) {
               String child = ruleChild(badge, name);

               if(!isSeededRuleName(name) && child != null) {
                  String line = oneLine(name);
                  rows.add(new Row(child, catalog.getString("Title rule") + ": " + line, line));
               }
            }
         }
      }
   }

   /**
    * @return the children of the title's rows; empty for null.
    */
   public static Set<String> children(RichTitle rt) {
      Set<String> children = new LinkedHashSet<>();

      for(Row row : rows(rt)) {
         children.add(row.child());
      }

      return children;
   }

   /**
    * Removes the chart's text IDs of run children that no longer have a row.
    */
   public static void prune(Viewsheet vs, String chartName, RichTitle rt) {
      prune(vs, chartName, children(rt), RichTitleLocalization::isRunChild);
   }

   /**
    * Removes the chart's text IDs of footer children that no longer have a row.
    * @param footer the chart's footer, or null when it has none any more.
    */
   public static void pruneFooter(Viewsheet vs, String chartName, RichTitle footer) {
      Set<String> live = new HashSet<>();
      footerRows(footer).forEach(row -> live.add(row.child()));
      prune(vs, chartName, live, child -> child.startsWith(FOOTER));
   }

   private static void prune(Viewsheet vs, String chartName, Set<String> live,
                             Predicate<String> owned)
   {
      if(vs == null) {
         return;
      }

      ViewsheetInfo info = vs.getViewsheetInfo();

      for(String key : info.getLocalComponents()) {
         String[] parts = Tool.split(key, SEPARATOR, false);

         if(parts.length == 2 && Objects.equals(parts[0], chartName) &&
            owned.test(parts[1]) && !live.contains(parts[1]))
         {
            info.setLocalID(key, null);
         }
      }
   }

   /**
    * @return the translator of the chart's text IDs; NONE when it has none.
    */
   public static RunTranslator translator(Viewsheet vs, String name) {
      if(vs == null || name == null) {
         return RunTranslator.NONE;
      }

      Map<String, String> ids = VSUtil.getLocalMap(vs, name);
      return ids.isEmpty() ? RunTranslator.NONE : child -> wholeID(ids.get(child));
   }

   /**
    * @return the translator of the text IDs of the chart's footer; NONE when the chart has no
    *         text IDs.
    */
   public static RunTranslator footerTranslator(Viewsheet vs, String name) {
      RunTranslator all = translator(vs, name);
      return all == RunTranslator.NONE ? all : child -> all.translate(FOOTER + child);
   }

   // reads the whole ID, so a design text with punctuation translates
   private static String wholeID(String id) {
      if(id == null || id.isEmpty()) {
         return null;
      }

      return Catalog.getCatalog(ThreadContext.getContextPrincipal(), Catalog.REPORT)
         .getIDString(id);
   }

   // true when the design value is literal and the runtime value is still that text
   private static boolean unwritten(String design, Object runtime) {
      return isLiteral(design) && runtime instanceof String && runtime.equals(design);
   }

   private static String oneLine(String text) {
      return text == null ? "" : text.trim().replaceAll("\\s+", " ");
   }

   private static final String SEPARATOR = "^_^";
}
