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

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFinding.Field;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleChecksTest {
   @Test
   void ownFontMissing() {
      TextRun run = new TextRun("r1", "Revenue");
      run.setFont(font("Lato"));

      Map<String, List<RichTitleFinding>> runs =
         check(title(run), roboto(), new Fake().missing("Lato")).runs();

      assertEquals(Map.of("r1", List.of(RichTitleFinding.font(Field.FONT, null, "Lato"))), runs);
   }

   @Test
   void missingFontSkipsGlyphs() {
      TextRun run = new TextRun("r1", "Revenue ▲ ★");
      run.setFont(font("Lato"));
      Fake probe = new Fake().missing("Lato").cannot("Lato", '▲', '★');

      assertEquals(List.of(RichTitleFinding.font(Field.FONT, null, "Lato")),
                   check(title(run), roboto(), probe).runs().get("r1"));
   }

   @Test
   void titleFontMissingOnce() {
      TextRun a = new TextRun("a", "one");
      TextRun b = new TextRun("b", "two");
      TextRun c = new TextRun("c", "★");
      Fake probe = new Fake().missing("Roboto").cannot("Roboto", '★');

      RichTitleChecks.Result result = check(title(a, b, c), roboto(), probe);

      assertEquals("Roboto", result.missingTitleFont());
      assertTrue(result.runs().isEmpty(), result.runs().toString());
   }

   @Test
   void titleFontMissingEvenWhenNoRunUsesIt() {
      TextRun run = new TextRun("r1", "x");
      run.setFont(font("Arial"));

      assertEquals("Roboto",
                   check(title(run), roboto(), new Fake().missing("Roboto")).missingTitleFont());
      assertNull(check(title(run), roboto(), new Fake()).missingTitleFont());
   }

   @Test
   void theDefaultTitleFontIsNamedByItsDeclaredFamily() {
      // a family no machine has, so Java resolves it to Dialog everywhere
      String family = "Rich Title Absent Family";
      // load the classes first, so no static default font takes the absent family
      openedTitleFormat();
      SreeEnv.setProperty("default.font.family", family);

      try {
         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setVizMark(VizMark.MODERN_LIGHT);
         info.initDefaultFormat();
         VSCompositeFormat fmt = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
         TextRun run = new TextRun("r1", "★");
         Fake probe = new Fake().missing(family).cannot("Dialog", '★').cannot(family, '★');

         assertEquals(family, check(title(run), fmt, probe).missingTitleFont());

         // opening the sheet renames the default font to the family Java resolved
         info.updateTitleDefaultFontSize();
         assertEquals("Dialog", fmt.getFont().getName(), "premise: the open path renamed it");

         RichTitleChecks.Result result = check(title(run), fmt, probe);

         assertEquals(family, result.missingTitleFont());
         assertTrue(result.runs().isEmpty(), result.runs().toString());
      }
      finally {
         SreeEnv.setProperty("default.font.family", null);
      }
   }

   private static VSCompositeFormat openedTitleFormat() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.updateTitleDefaultFontSize();
      VSCompositeFormat fmt = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
      check(title(new TextRun("r1", "★")), fmt, new Fake());
      return fmt;
   }

   @Test
   void ruleFontMissing() {
      TextRun run = new TextRun("r1", "Revenue");
      run.setHighlightGroup(group(rule("Behind", font("Lato"))));

      assertEquals(List.of(RichTitleFinding.font(Field.RULE, "Behind", "Lato")),
                   check(title(run), roboto(), new Fake().missing("Lato")).runs().get("r1"));
   }

   @Test
   void valueGlyphs() {
      TextRun run = new TextRun("r1", "Revenue → 12% ★");
      Fake probe = new Fake().cannot("Roboto", '→', '★');

      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "→★")),
                   check(title(run), roboto(), probe).runs().get("r1"));
   }

   @Test
   void pointerCharsLeftOut() {
      Fake probe = new Fake().cannot("Roboto", '▲', '★');

      TextRun literal = new TextRun("a", "Revenue ▲ 12% ★");
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "★")),
                   check(title(literal), roboto(), probe).runs().get("a"));

      TextRun variable = new TextRun("b", "$(v) ▲");
      assertNull(check(title(variable), roboto(), probe).runs().get("b"));

      TextRun script = new TextRun("c", "=Text1.value");
      script.getValue().setRValue("▲ 5%");
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "▲")),
                   check(title(script), roboto(), probe).runs().get("c"));

      TextRun quoted = new TextRun("d", "=x > 0 ? '▲' : '★'");
      quoted.getValue().setRValue("▲");
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "★")),
                   check(title(quoted), roboto(), probe).runs().get("d"));
   }

   @Test
   void quotedStringsHandleEscapesAndUnclosedQuotes() {
      Fake probe = new Fake().cannot("Roboto", '▲', '★');

      TextRun escaped = new TextRun("a", "=x ? \"say \\\"▲\" : 'a\\'▲'");
      escaped.getValue().setRValue("★");
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "★")),
                   check(title(escaped), roboto(), probe).runs().get("a"));

      TextRun open = new TextRun("b", "=x ? '▲");
      open.getValue().setRValue("▲");
      assertNull(check(title(open), roboto(), probe).runs().get("b"));
   }

   @Test
   void nullTextStateWordsAndTooltip() {
      Fake probe = new Fake().cannot("Roboto", '★');

      TextRun none = new TextRun("n", "=x");
      none.setNullText("★ none");
      assertEquals(List.of(RichTitleFinding.glyph(Field.NULL_TEXT, null, "Roboto", "★")),
                   check(title(none), roboto(), probe).runs().get("n"));

      BadgeRun badge = new BadgeRun("g", "12%");
      badge.setShowStateWord(true);
      badge.setHighlightGroup(group(rule("Better", null), rule("★ Top", null)));
      assertEquals(List.of(RichTitleFinding.glyph(Field.STATE_WORD, null, "Roboto", "★")),
                   check(title(badge), roboto(), probe).runs().get("g"));

      badge.setShowStateWord(false);
      assertNull(check(title(badge), roboto(), probe).runs().get("g"));

      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("★ note");
      RichTitle rt = title(info);
      rt.setInfoFootnote(true);
      Fake footnote = new Fake().cannot("Footnote", '★');
      assertEquals(List.of(RichTitleFinding.glyph(Field.TOOLTIP, null, "Footnote", "★")),
                   check(rt, format("Footnote"), footnote).runs().get("i"));

      rt.setInfoFootnote(false);
      assertNull(check(rt, format("Footnote"), footnote).runs().get("i"));
   }

   @Test
   void ruleFontGlyphs() {
      TextRun run = new TextRun("r1", "★");
      run.setFont(font("Arial"));
      run.setHighlightGroup(group(rule("Behind", font("Roboto"))));
      Fake probe = new Fake().cannot("Roboto", '★');

      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, "Behind", "Roboto", "★")),
                   check(title(run), format("Verdana"), probe).runs().get("r1"));
   }

   @Test
   void ignoredCharacters() {
      String ignored = "a‍b️ c d\nx\t";
      Fake probe = new Fake().cannot("Roboto", '‍', '️', ' ', ' ', '\n', '\t');
      assertNull(check(title(new TextRun("r1", ignored)), roboto(), probe).runs().get("r1"));

      TextRun script = new TextRun("r2", "=Text1.value");
      script.getValue().setRValue("🔺️");
      Fake emoji = new Fake().cannot("Roboto", 0x1F53A, 0xFE0F);
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "🔺")),
                   check(title(script), roboto(), emoji).runs().get("r2"));
   }

   @Test
   void hiddenRunsAndSymbols() {
      TextRun hidden = new TextRun("h", "=x");
      hidden.setDriver("=driver");
      hidden.setHideWhenEmpty(true);
      hidden.setNullText("★");
      assertTrue(hidden.isHidden());
      Fake probe = new Fake().cannot("Roboto", '★').missing("Lato");

      assertEquals(List.of(RichTitleFinding.glyph(Field.NULL_TEXT, null, "Roboto", "★")),
                   check(title(hidden), roboto(), probe).runs().get("h"));

      SymbolRun up = new SymbolRun("u", SymbolShape.UP);
      up.setFont(font("Lato"));
      assertTrue(check(title(up), roboto(), probe).runs().isEmpty());
   }

   @Test
   void literalRunsNeverShowTheirNullText() {
      TextRun literal = new TextRun("r1", "Revenue");
      literal.setNullText("★ none");

      assertNull(check(title(literal), roboto(), new Fake().cannot("Roboto", '★')).runs()
                    .get("r1"));
   }

   @Test
   void quotedStringsStayCheckedWhenTheValueIsNull() {
      TextRun run = new TextRun("r1", "=x ? '★' : 'b'");

      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "★")),
                   check(title(run), roboto(), new Fake().cannot("Roboto", '★')).runs().get("r1"));
   }

   @Test
   void resultIsUnmodifiable() {
      TextRun run = new TextRun("r1", "★");
      RichTitleChecks.Result result =
         check(title(run), roboto(), new Fake().cannot("Roboto", '★'));

      assertThrows(UnsupportedOperationException.class, () -> result.runs().put("x", List.of()));
      assertThrows(UnsupportedOperationException.class, () -> result.runs().get("r1").clear());
   }

   @Test
   void commentsAreNotStrings() {
      Fake probe = new Fake().cannot("Roboto", '▲', '★');

      TextRun block = new TextRun("a", "=/* don't */ '▲'");
      block.getValue().setRValue("▲");
      assertNull(check(title(block), roboto(), probe).runs().get("a"));

      TextRun line = new TextRun("b", "=x // it's\n? '▲' : '★'");
      line.getValue().setRValue("★");
      assertNull(check(title(line), roboto(), new Fake().cannot("Roboto", '▲')).runs().get("b"));
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "★")),
                   check(title(line), roboto(), probe).runs().get("b").subList(0, 1));

      TextRun inString = new TextRun("c", "='a//b ★' + 1");
      inString.getValue().setRValue("1");
      assertEquals(List.of(RichTitleFinding.glyph(Field.VALUE, null, "Roboto", "★")),
                   check(title(inString), roboto(), probe).runs().get("c"));

      TextRun open = new TextRun("d", "='a' /* '★'");
      open.getValue().setRValue("1");
      assertNull(check(title(open), roboto(), probe).runs().get("d"));
   }

   private static RichTitleChecks.Result check(RichTitle rt, VSCompositeFormat fmt, FontProbe p) {
      return RichTitleChecks.check(rt, fmt, RunTranslator.NONE, p);
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(Arrays.asList(runs));
      rt.getCells().add(cell);
      return rt;
   }

   private static VSCompositeFormat roboto() {
      return format("Roboto");
   }

   private static VSCompositeFormat format(String family) {
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setFont(font(family));
      return format;
   }

   private static Font font(String family) {
      return new Font(family, Font.PLAIN, 12);
   }

   private static RunHighlight rule(String name, Font font) {
      RunHighlight rule = new RunHighlight();
      rule.setName(name);

      if(font != null) {
         rule.setFont(font);
      }

      return rule;
   }

   private static RunHighlightGroup group(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }

   private static final class Fake implements FontProbe {
      Fake missing(String... names) {
         missing.addAll(Arrays.asList(names));
         return this;
      }

      Fake cannot(String name, int... codePoints) {
         Set<Integer> set = cannot.computeIfAbsent(name, k -> new HashSet<>());

         for(int cp : codePoints) {
            set.add(cp);
         }

         return this;
      }

      @Override
      public boolean isMissing(Font font) {
         return missing.contains(font.getName());
      }

      @Override
      public int[] undrawable(Font font, String text) {
         Set<Integer> bad = cannot.getOrDefault(font.getName(), Set.of());
         return text == null ? new int[0] :
            text.codePoints().filter(bad::contains).distinct().toArray();
      }

      private final Set<String> missing = new HashSet<>();
      private final Map<String, Set<Integer>> cannot = new HashMap<>();
   }
}
