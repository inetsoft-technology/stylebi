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

import inetsoft.report.StyleFont;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSFormat;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFinding.Field;

import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Finds the fonts the server lacks and the characters its fonts can't draw, per run.
 */
public final class RichTitleChecks {
   /**
    * The up and down pointer characters, which have a symbol of their own.
    */
   private static final int[] POINTER_CHARS = {
      0x25B2, 0x25B3, 0x25B4, 0x25B5, 0x23F6, 0x1F53A, 0x1F53C,
      0x25BC, 0x25BD, 0x25BE, 0x25BF, 0x23F7, 0x1F53B, 0x1F53D
   };

   private RichTitleChecks() {
   }

   /**
    * The findings per run id, and the title font when the server lacks it.
    */
   public record Result(Map<String, List<RichTitleFinding>> runs, String missingTitleFont) {
   }

   /**
    * @return the findings of the title's runs, hidden ones included.
    */
   public static Result check(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr,
                              FontProbe probe)
   {
      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      Font inherited = inheritedFont(titleFormat);
      String missingTitleFont = probe.isMissing(inherited) ? inherited.getName() : null;
      Map<String, List<RichTitleFinding>> runs = new LinkedHashMap<>();

      for(TitleRun run : rt.getRuns()) {
         List<RichTitleFinding> findings = new ArrayList<>();

         if(run instanceof TextRun) {
            checkText((TextRun) run, titleFormat, inherited, translator, probe, findings);
         }
         else if(run instanceof SymbolRun && rt.isInfoFootnote() &&
            ((SymbolRun) run).getShape() == SymbolShape.INFO)
         {
            checkTooltip((SymbolRun) run, inherited, translator, probe, findings);
         }

         if(!findings.isEmpty()) {
            runs.put(run.getId(), findings);
         }
      }

      Map<String, List<RichTitleFinding>> frozen = new LinkedHashMap<>();
      runs.forEach((id, list) -> frozen.put(id, List.copyOf(list)));
      return new Result(Collections.unmodifiableMap(frozen), missingTitleFont);
   }

   /**
    * @return the font of runs without their own, named by the family the browser draws: the
    *         product default keeps its declared family, which opening a sheet replaces with the
    *         family Java resolved it to, Dialog when the server lacks it.
    */
   private static Font inheritedFont(VSCompositeFormat titleFormat) {
      Font font = RichTitleResolver.font(new TextRun("", ""), titleFormat, false);

      if(StyleFont.isDefaultFont(font) || isDefaultsFont(titleFormat)) {
         return new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, font.getStyle(), font.getSize());
      }

      return font;
   }

   // neither the author nor a CSS rule sets the font, as VSCompositeFormat.getFont reads it
   private static boolean isDefaultsFont(VSCompositeFormat titleFormat) {
      if(titleFormat == null) {
         return true;
      }

      VSFormat user = titleFormat.getUserDefinedFormat();
      return !user.isFontDefined() && !user.isFontValueDefined() &&
         !titleFormat.getCSSFormat().isFontValueDefined();
   }

   private static void checkText(TextRun run, VSCompositeFormat titleFormat, Font inherited,
                                 RunTranslator tr, FontProbe probe,
                                 List<RichTitleFinding> findings)
   {
      List<RunHighlight> rules = run.getHighlightGroup() == null ? List.of() :
         run.getHighlightGroup().getRules();

      if(run.getFont() != null && probe.isMissing(run.getFont())) {
         findings.add(RichTitleFinding.font(Field.FONT, null, run.getFont().getName()));
      }

      for(RunHighlight rule : rules) {
         if(rule.getFont() != null && probe.isMissing(rule.getFont())) {
            findings.add(RichTitleFinding.font(Field.RULE, rule.getName(),
                                               rule.getFont().getName()));
         }
      }

      String design = run.getValue().getDValue();
      List<String> valueTexts = new ArrayList<>();
      if(run.getValue().getRuntimeValue(true) != null) {
         valueTexts.add(RichTitleText.runText(run, titleFormat, tr));
      }
      List<String> quoted = design != null && design.startsWith("=") ? quotedStrings(design) :
         List.of();
      valueTexts.addAll(quoted);

      List<String> stateTexts = new ArrayList<>();

      if(run instanceof BadgeRun && ((BadgeRun) run).isShowStateWord()) {
         for(RunHighlight rule : rules) {
            stateTexts.add(RichTitleLocalization.ruleWord(run, rule.getName(), tr));
         }
      }

      String nullText = RichTitleLocalization.nullText(run, tr);
      List<String> nullTexts = nullText == null || RichTitleLocalization.isLiteral(design) ?
         List.of() : List.of(nullText);
      Set<Integer> pointers = new HashSet<>();

      if(design != null) {
         String typed = design.startsWith("=") ? String.join("", quoted) : design;
         typed.codePoints().filter(RichTitleChecks::isPointer).forEach(pointers::add);
      }

      List<Font> fonts = new ArrayList<>();
      List<String> ruleNames = new ArrayList<>();
      fonts.add(run.getFont() == null ? inherited :
                   RichTitleResolver.font(run, titleFormat, false));
      ruleNames.add(null);

      for(RunHighlight rule : rules) {
         if(rule.getFont() != null) {
            fonts.add(rule.getFont());
            ruleNames.add(rule.getName());
         }
      }

      for(int i = 0; i < fonts.size(); i++) {
         glyphs(Field.VALUE, ruleNames.get(i), fonts.get(i), valueTexts, pointers, probe,
                findings);
         glyphs(Field.NULL_TEXT, ruleNames.get(i), fonts.get(i), nullTexts, Set.of(), probe,
                findings);
         glyphs(Field.STATE_WORD, ruleNames.get(i), fonts.get(i), stateTexts, Set.of(), probe,
                findings);
      }
   }

   private static void checkTooltip(SymbolRun run, Font footnote, RunTranslator tr,
                                    FontProbe probe, List<RichTitleFinding> findings)
   {
      String text = RichTitleLocalization.tooltipText(run, tr);
      glyphs(Field.TOOLTIP, null, footnote,
             text == null ? List.of() : List.of(text), Set.of(), probe, findings);
   }

   private static void glyphs(Field field, String rule, Font font, List<String> texts,
                              Set<Integer> leftOut, FontProbe probe,
                              List<RichTitleFinding> findings)
   {
      if(probe.isMissing(font)) {
         return;
      }

      Set<Integer> chars = new LinkedHashSet<>();

      for(String text : texts) {
         for(int cp : probe.undrawable(font, text)) {
            if(!isIgnored(cp) && !leftOut.contains(cp)) {
               chars.add(cp);
            }
         }
      }

      if(chars.isEmpty()) {
         return;
      }

      StringBuilder buffer = new StringBuilder();
      chars.forEach(buffer::appendCodePoint);
      findings.add(RichTitleFinding.glyph(field, rule, font.getName(), buffer.toString()));
   }

   private static boolean isPointer(int cp) {
      for(int pointer : POINTER_CHARS) {
         if(pointer == cp) {
            return true;
         }
      }

      return false;
   }

   private static boolean isIgnored(int cp) {
      return Character.isWhitespace(cp) || Character.isSpaceChar(cp) ||
         Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT ||
         cp >= 0xFE00 && cp <= 0xFE0F || cp >= 0xE0100 && cp <= 0xE01EF;
   }

   // string literals of a script, outside // and /* */ comments; a backslash escapes the next
   // character, and an unclosed string or comment runs to the end
   private static List<String> quotedStrings(String script) {
      List<String> strings = new ArrayList<>();
      int i = 0;

      while(i < script.length()) {
         char c = script.charAt(i);

         if(c == '\'' || c == '"') {
            StringBuilder content = new StringBuilder();
            i++;

            while(i < script.length() && script.charAt(i) != c) {
               if(script.charAt(i) == '\\' && i + 1 < script.length()) {
                  i++;
               }

               content.append(script.charAt(i++));
            }

            i++;
            strings.add(content.toString());
         }
         else if(c == '/' && i + 1 < script.length() && script.charAt(i + 1) == '/') {
            while(i < script.length() && script.charAt(i) != '\n') {
               i++;
            }
         }
         else if(c == '/' && i + 1 < script.length() && script.charAt(i + 1) == '*') {
            int end = script.indexOf("*/", i + 2);
            i = end < 0 ? script.length() : end + 2;
         }
         else {
            i++;
         }
      }

      return strings;
   }
}
