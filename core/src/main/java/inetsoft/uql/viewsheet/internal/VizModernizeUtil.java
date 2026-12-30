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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.composition.graph.ChartFormatDefaults;
import inetsoft.report.internal.graph.ChartCreationDefaults;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.TabVSAssembly;
import inetsoft.report.TableDataPath;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.graph.AxisDescriptor;
import inetsoft.uql.viewsheet.graph.CandleVSChartInfo;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.CompositeTextFormat;
import inetsoft.uql.viewsheet.graph.GanttVSChartInfo;
import inetsoft.uql.viewsheet.graph.RelationVSChartInfo;
import inetsoft.uql.viewsheet.graph.TextFormat;
import inetsoft.uql.viewsheet.graph.TitleDescriptor;
import inetsoft.uql.viewsheet.graph.TitlesDescriptor;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartRef;
import inetsoft.uql.viewsheet.vslayout.LayoutInfo;
import inetsoft.uql.viewsheet.vslayout.PrintLayout;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import inetsoft.uql.viewsheet.vslayout.VSEditableAssemblyLayout;

import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Public entry points onto a dashboard's chrome: modernize, revert, applyMark, reseed and
 * resetToModern. These five funnel into seedAll, which is what keeps them from drifting apart - each
 * just picks the targets and the mark, and seedAll does the stamping, seeding and shared-frame
 * invalidation. applyLightForExport is separate: it writes default colours only, on an export copy.
 * They live in this package because seedChromeDefaults is protected.
 *
 * Nothing here is automatic - none of it runs unless somebody asks. modernize and revert are the
 * one-way pair and leave a mixed dashboard mixed: modernize touches only unmarked content, revert
 * only marked. applyMark is the per-dashboard switch and deliberately does not - it moves every
 * target that differs, so setting a mode or dark on a mixed dashboard stamps the deliberately
 * legacy assemblies too, which is what a per-dashboard control means.
 */
public final class VizModernizeUtil {
   private VizModernizeUtil() {
   }

   /**
    * Whether this sheet holds anything Modernize would act on: the sheet's own info, or any
    * assembly of its own, carrying no mark.
    */
   public static boolean hasUnmarked(Viewsheet vs) {
      return !unmarked(vs).isEmpty();
   }

   /**
    * Stamp and seed every unmarked assembly, and the sheet itself. Returns how many were touched.
    *
    * A no-op returning 0 when the gate is off: VizMark.fromGate() has no mark to give, and
    * modernizing into a legacy gate would produce content that reverts the moment the gate turns
    * on. Callers still gate explicitly - this is a floor, not the policy.
    */
   public static int modernize(Viewsheet vs) {
      return modernize(vs, VizMark.fromGate());
   }

   /**
    * As above, with the mark the author chose. A no-op returning 0 when the mark is null.
    */
   public static int modernize(Viewsheet vs, VizMark mark) {
      // unmarked(), not applyMark()'s differing predicate: an already-marked sibling (e.g. dark)
      // must survive a light-gated modernize untouched, which "differs from target mark" would not
      return mark == null ? 0 : moveMark(vs, mark, unmarked(vs));
   }

   /**
    * The mark for the author's light or dark choice in the Modernize dialog: the gate's when there
    * is no choice, and null, so nothing is modernized, when the gate is off.
    */
   public static VizMark chosenMark(Boolean dark) {
      VizMark gate = VizMark.fromGate();

      if(gate == null || dark == null) {
         return gate;
      }

      return dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
   }

   /**
    * Whether this sheet holds anything Revert would act on: the sheet's own info, or any assembly
    * of its own, carrying a mark.
    *
    * No gate term, unlike the modernizable flag: Revert is offered under both gate states on purpose,
    * so an author in a modern org can keep one dashboard classic.
    */
   public static boolean hasMarked(Viewsheet vs) {
      return !marked(vs).isEmpty();
   }

   /**
    * Clear the mark on every marked assembly, and on the sheet itself, then re-seed each through
    * the same hook creation uses. Returns how many were touched.
    *
    * No reverser is written: with the mark cleared, seedChromeDefaults writes the legacy branch of
    * every ternary, which is the identical call a gate-off creation makes. A property added to what
    * Modernize does is therefore reverted by the same edit to the same method, or it is not added.
    *
    * No gate floor, unlike modernize(): modernizing into a closed gate produces content that
    * changes appearance the moment the gate opens, and clearing a mark has no such hazard.
    */
   public static int revert(Viewsheet vs) {
      int count = applyMark(vs, null);

      // a classic dashboard has no appearance to follow; a later Modernize must not be re-stamped
      ViewsheetInfo info = vs.getViewsheetInfo();

      if(info != null) {
         info.setVizTheme(null);
         info.setFollowSnapshot(null);
      }

      return count;
   }

   /**
    * Move every target to one mark: stamp each info whose mark differs, then re-seed it through
    * the hook creation uses. Returns how many were touched. The only route that can express a
    * MODERN_LIGHT to MODERN_DARK flip, which neither of the one-way operations above can reach.
    */
   public static int applyMark(Viewsheet vs, VizMark mark) {
      return moveMark(vs, mark, collect(vs, info -> info.getVizMark() != mark));
   }

   /**
    * The mark a host page asks for with its theme attribute: light or dark, compared ignoring case.
    * Null for anything else, so an unsupported value stamps nothing and the dashboard is followed.
    */
   public static VizMark markForTheme(String theme) {
      if(theme == null) {
         return null;
      }

      String value = theme.trim();

      if("light".equalsIgnoreCase(value)) {
         return VizMark.MODERN_LIGHT;
      }

      if("dark".equalsIgnoreCase(value)) {
         return VizMark.MODERN_DARK;
      }

      return null;
   }

   /**
    * Move every assembly that already carries a mark to this mark, and leave the unmarked ones
    * as they are. Unlike {@link #applyMark}, a classic assembly is not modernized: the host's theme
    * only chooses between the looks a dashboard already has. Author-set values survive, since the
    * seeding only rewrites defaults. Returns how many were touched; a sheet with no mark is not
    * changed. Assemblies of an embedded viewsheet are skipped, as for every other mark move.
    */
   public static int applyMarkToMarked(Viewsheet vs, VizMark mark) {
      if(mark == null) {
         return 0;
      }

      return moveMark(vs, mark, collect(vs, info -> info.getVizMark() != null &&
                                                    info.getVizMark() != mark));
   }

   /**
    * Take the marks and defaults of a dashboard back to the light state it was stored in, after
    * {@link #applyMarkToMarked} moved the copy from dark to light: what the dark seed overwrote
    * and the light seed writes back differently from a never-darkened table is restored.
    */
   public static void restoreStoredLight(Viewsheet vs) {
      for(VSAssemblyInfo info : collect(vs, i -> i instanceof TableDataVSAssemblyInfo)) {
         ((TableDataVSAssemblyInfo) info).restoreStartingForeground();
      }
   }

   /**
    * Gives the items of the selection lists, trees and input lists of a sheet the light ink where a
    * view run under the dark mark left the dark one, and changes nothing else. For a private copy.
    */
   public static void lightenItemInk(Viewsheet vs) {
      for(VSAssemblyInfo info : collect(vs, i -> i.getVizMark() != null)) {
         info.lightenItemInk();
      }
   }

   /**
    * As above for the info of one assembly whose state was restored while it shows the light mark
    * (Bug #85409): a bookmark saved under the dark mark writes the starting black text of a table
    * back as defined, which the light seed does not undo.
    */
   public static void restoreStoredLight(VSAssemblyInfo info) {
      if(info instanceof TableDataVSAssemblyInfo) {
         ((TableDataVSAssemblyInfo) info).restoreStartingForeground();
      }
   }

   /**
    * Give the assemblies that are not in the given set the DEFAULT look a new light assembly of
    * their type gets, which the light seed alone does not give an assembly created under a dark
    * mark (it leaves the defined flags the dark seed wrote). Only DEFAULT tiers change. The
    * supplier gives the stored light sheet, on which each assembly's twin is created.
    */
   public static void refreshLightDefaults(Viewsheet vs, Set<String> except,
                                           java.util.function.Supplier<Viewsheet> lightHost)
   {
      Viewsheet host = null;

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(!(assembly instanceof VSAssembly vsa) || vsa.getVSAssemblyInfo() == null) {
            continue;
         }

         VSAssemblyInfo info = vsa.getVSAssemblyInfo();

         if(info.getVizMark() == null || info.isEmbedded() || info.getName() == null ||
            except.contains(info.getName()) || info.chromeSlots().isEmpty())
         {
            continue;
         }

         if(host == null) {
            // the stored light sheet: a new assembly is created on it as the light session would
            host = lightHost.get();
         }

         VSAssemblyInfo twin = lightTwin(vsa, host);
         VizMark was = info.getVizMark();

         if(twin == null) {
            ChromeReset.refreshDefaults(info, ChromeReset.freshDefaults(info, VizMark.MODERN_LIGHT));
         }
         else {
            // the DEFAULT tier is the twin's as it is, flags included, which a copy of the values
            // cannot reproduce
            for(TableDataPath path : twin.getFormatInfo().getPaths()) {
               VSCompositeFormat from = twin.getFormatInfo().getFormat(path);
               VSCompositeFormat to = info.getFormatInfo().getFormat(path);

               if(from != null && to != null) {
                  to.setDefaultFormat((VSFormat) from.getDefaultFormat().clone());
               }
            }
         }

         info.setVizMark(was);
      }
   }

   // an assembly of the type created the way the composer creates one, on a light host
   private static VSAssemblyInfo lightTwin(VSAssembly assembly, Viewsheet host) {
      if(host == null) {
         return null;
      }

      try {
         VSAssembly twin = assembly.getClass().getConstructor(Viewsheet.class, String.class)
            .newInstance(host, assembly.getName());

         if(assembly.getVSAssemblyInfo() instanceof TextVSAssemblyInfo text) {
            ((TextVSAssemblyInfo) twin.getVSAssemblyInfo()).initCard(text);
         }

         twin.getVSAssemblyInfo().initDefaultFormat();
         // the sheet completes an assembly's formats when it takes it in
         host.addAssembly(twin);
         host.removeAssembly(twin.getName());
         return twin.getVSAssemblyInfo();
      }
      catch(Exception | LinkageError e) {
         return null;
      }
   }

   /**
    * Whether {@link #applyMarkToMarked} would touch anything: some own info carries a mark other
    * than the given one.
    */
   public static boolean hasMarkedOtherThan(Viewsheet vs, VizMark mark) {
      return mark != null &&
         !collect(vs, info -> info.getVizMark() != null && info.getVizMark() != mark).isEmpty();
   }

   /**
    * Reset the sheet itself and every assembly of its own, marked or not, to what a new assembly
    * of its type gets under the sheet's mark, or the gate's when the sheet has none: author look
    * values go, the DEFAULT look is today's, and every target is stamped and seeded. Embedded
    * dashboards (their content and their container here), shapes and images keep their look.
    * Returns how many were touched; 0, with nothing changed, when there is no mark to give.
    */
   public static int resetToModern(Viewsheet vs) {
      return resetToModern(vs, info -> ChartCreationDefaults.SourceOrder.NONE);
   }

   /**
    * As above, with a reader per chart for the source order a waterfall saves.
    */
   public static int resetToModern(
      Viewsheet vs, Function<ChartVSAssemblyInfo, ChartCreationDefaults.SourceOrder> orders)
   {
      return resetToModern(vs, null, orders);
   }

   /**
    * As above, under the mark the author chose; a null mark falls back to the sheet's, then the
    * gate's.
    */
   public static int resetToModern(
      Viewsheet vs, VizMark chosen,
      Function<ChartVSAssemblyInfo, ChartCreationDefaults.SourceOrder> orders)
   {
      VizMark mark = vs.getVSAssemblyInfo() == null ? null : vs.getVSAssemblyInfo().getVizMark();
      mark = chosen != null ? chosen : mark != null ? mark : VizMark.fromGate();

      if(mark == null) {
         return 0;
      }

      List<VSAssemblyInfo> targets = collect(vs, info -> true);

      for(VSAssemblyInfo info : targets) {
         // an embedded dashboard's container keeps the look the host shows it with
         if(!isEmbeddedContainer(vs, info)) {
            resetChrome(info, mark, orders);
         }
      }

      seedAll(vs, mark, targets, true, true);
      restoreContainedSliders(targets);
      keepOnBottomTabs(vs);
      return targets.size();
   }

   private static boolean isEmbeddedContainer(Viewsheet vs, VSAssemblyInfo info) {
      return info instanceof ViewsheetVSAssemblyInfo && info != vs.getVSAssemblyInfo();
   }

   /**
    * Clears the author's look on one assembly over DEFAULT tiers refreshed from a new instance.
    */
   private static void resetChrome(
      VSAssemblyInfo info, VizMark mark,
      Function<ChartVSAssemblyInfo, ChartCreationDefaults.SourceOrder> orders)
   {
      // shapes and images keep their look
      if(info.chromeSlots().isEmpty()) {
         return;
      }

      VSAssemblyInfo fresh = ChromeReset.freshDefaults(info, mark);
      ChromeReset.refreshDefaults(info, fresh);

      if(info instanceof ChartVSAssemblyInfo chart) {
         resetSlots(chart.formatSlots(), info, fresh);
         // after the object font, which the label defaults copy
         ChartFormatDefaults.fix(chart);
         resetSlots(ChartChromeSlots.of(chart), info, fresh);
         // the new mark's creation-time binding, before the per-type seeds read it; the runtime
         // stays for the legend count's draw of the cached data
         ChartCreationDefaults.forResetCopy(
            chart.getVSChartInfo(), VizContext.of(mark), orders.apply(chart));
      }
      else {
         resetSlots(info.chromeSlots(), info, fresh);
         ChromeReset.pinTitleFont(info, fresh);
      }
   }

   private static void resetSlots(List<ChromeSlot> slots, VSAssemblyInfo info,
                                  VSAssemblyInfo fresh)
   {
      for(ChromeSlot slot : slots) {
         if(!slot.isExpression(info)) {
            slot.reset(info, fresh);
         }
      }
   }

   /**
    * Stamp and seed the targets, after an unmarked target moving to a modern mark drops its
    * residue and keeps the padding and axis titles its classic look shows. A mark change re-seeds
    * sizes and title lanes, so it re-flushes bottom-tabs children as a density change does.
    * Nothing moves when nothing was seeded. A chart leaving the classic look requests a legend
    * count; one already marked keeps its saved verdict.
    */
   private static int moveMark(Viewsheet vs, VizMark mark, List<VSAssemblyInfo> targets) {
      if(mark != null) {
         for(VSAssemblyInfo info : targets) {
            // only content leaving the classic look
            if(info.getVizMark() == null) {
               clearResidue(info);
               keepClassicPadding(info);

               // classic to marked takes a count; marked to marked keeps the saved verdict
               if(info instanceof ChartVSAssemblyInfo chart) {
                  chart.requestLegendCount();
                  keepClassicTitles(chart);
               }
            }
         }
      }

      int seeded = seedAll(vs, mark, targets, true, true);

      if(seeded > 0) {
         restoreContainedSliders(targets);
         keepOnBottomTabs(vs);
      }

      return seeded;
   }

   /**
    * Clears the author values the classic look resolves to without them; returns how many.
    */
   static int clearResidue(VSAssemblyInfo info) {
      List<ChromeSlot> slots = info.chromeSlots();
      List<Integer> objectLevel = new ArrayList<>();
      List<ChromeSlot> others = new ArrayList<>();

      for(int i = 0; i < slots.size(); i++) {
         ChromeSlot slot = slots.get(i);

         // an undecodable value matches nothing
         if(slot.residueEligible() && slot.isAuthorSet(info) && !slot.isExpression(info) &&
            slot.authorValue(info) != null)
         {
            if(slot.objectLevel()) {
               objectLevel.add(i);
            }
            else {
               others.add(slot);
            }
         }
      }

      int cleared = 0;
      List<Object> before = objectLevel.isEmpty() ? null :
         resolveAll(slots, classic(info, List.of()));

      // one at a time, as other slots inherit the object format and must resolve as before
      for(int i : objectLevel) {
         ChromeSlot slot = slots.get(i);
         List<Object> after = resolveAll(slots, classic(info, List.of(slot)));
         boolean residue = Objects.equals(slot.authorValue(info), after.get(i));

         for(int j = 0; residue && j < slots.size(); j++) {
            residue = j == i || Objects.equals(before.get(j), after.get(j));
         }

         if(residue) {
            slot.clearAuthor(info);
            // what info now resolves to
            before = after;
            cleared++;
         }
      }

      // none inherits from another, so one clone serves them all
      if(!others.isEmpty()) {
         VSAssemblyInfo shadow = classic(info, others);

         for(ChromeSlot slot : others) {
            if(Objects.equals(slot.authorValue(info), slot.resolvedValue(shadow))) {
               slot.clearAuthor(info);
               cleared++;
            }
         }
      }

      return cleared;
   }

   /**
    * Makes a padding the classic look shows, other than the classic default, the author's, so the
    * modern seed and a later Revert keep it. A file saved before the flag existed carries none.
    * A format.css padding is already kept, and an unmarked slider draws no unflagged padding.
    */
   private static void keepClassicPadding(VSAssemblyInfo info) {
      Insets padding = info.getPadding();

      if(padding == null || info.isUserPadding() || info.isCssPaddingDefined() ||
         info instanceof TimeSliderVSAssemblyInfo)
      {
         return;
      }

      if(!padding.equals(info.defaultPadding(VizContext.of(info)))) {
         info.setUserPadding(true);
      }
   }

   /**
    * Makes each axis title the classic look shows by its own default the author's, so the modern
    * seed keeps it. One the author or a format.css shows or hides already decides.
    */
   private static void keepClassicTitles(ChartVSAssemblyInfo chart) {
      ChartVSAssemblyInfo shadow = (ChartVSAssemblyInfo) classic(chart, List.of());
      keepClassicTitles(chart.getChartDescriptor(), shadow.getChartDescriptor());
      // a script-made runtime copy, which the render prefers
      keepClassicTitles(chart.getRTChartDescriptor(), shadow.getRTChartDescriptor());
   }

   private static void keepClassicTitles(ChartDescriptor desc, ChartDescriptor classic) {
      TitlesDescriptor titles = desc == null ? null : desc.getTitlesDescriptor();
      TitlesDescriptor shown = classic == null ? null : classic.getTitlesDescriptor();

      if(titles == null || shown == null) {
         return;
      }

      keepClassicTitle(titles.getXTitleDescriptor(), shown.getXTitleDescriptor());
      keepClassicTitle(titles.getX2TitleDescriptor(), shown.getX2TitleDescriptor());
      keepClassicTitle(titles.getYTitleDescriptor(), shown.getYTitleDescriptor());
      keepClassicTitle(titles.getY2TitleDescriptor(), shown.getY2TitleDescriptor());
   }

   private static void keepClassicTitle(TitleDescriptor title, TitleDescriptor classic) {
      CompositeValue<?> tiers = classic == null ? null : classic.chromeValue("visible");

      if(title != null && tiers != null && classic.isVisible() && !tiers.hasUserValue() &&
         !tiers.hasCssValue())
      {
         title.setVisible(true);
      }
   }

   private static List<Object> resolveAll(List<ChromeSlot> slots, VSAssemblyInfo shadow) {
      List<Object> values = new ArrayList<>(slots.size());

      for(ChromeSlot slot : slots) {
         values.add(slot.resolvedValue(shadow));
      }

      return values;
   }

   /**
    * A clone of info as Revert and a render leave it, less the given author values.
    */
   private static VSAssemblyInfo classic(VSAssemblyInfo info, List<ChromeSlot> cleared) {
      VSAssemblyInfo shadow = info.clone();
      shadow.setVizMark(null);
      detachRuntimeAxes(shadow);

      for(ChromeSlot slot : cleared) {
         slot.clearAuthor(shadow);
      }

      shadow.seedChromeDefaults(VizContext.of(shadow));

      // seeds skip a format.css padding, which is then the classic one
      if(!shadow.isUserPadding()) {
         shadow.resetPadding(VizContext.of(shadow));
      }

      if(shadow instanceof ChartVSAssemblyInfo chart) {
         ChartFormatDefaults.fix(chart);
      }

      return shadow;
   }

   /**
    * Drops the runtime axes a clone shares with the original, which the CSS pass writes.
    */
   private static void detachRuntimeAxes(VSAssemblyInfo shadow) {
      VSChartInfo cinfo = shadow instanceof ChartVSAssemblyInfo chart ?
         chart.getVSChartInfo() : null;

      if(cinfo == null) {
         return;
      }

      cinfo.setRTAxisDescriptor(null);
      cinfo.setRTAxisDescriptor2(null);

      for(ChartRef[] refs : new ChartRef[][] { cinfo.getXFields(), cinfo.getRTXFields(),
                                              cinfo.getYFields(), cinfo.getRTYFields() })
      {
         for(ChartRef ref : refs) {
            if(ref instanceof VSChartRef vsRef) {
               vsRef.setRTAxisDescriptor(null);
            }
         }
      }
   }

   /**
    * Re-seed every target under the mark it already holds, stamping nothing. For a density change,
    * which moves no mark and so collects nothing through applyMark, but still has to re-fire the
    * density-derived control-height substitution and move a density size.
    */
   public static int reseed(Viewsheet vs) {
      List<VSAssemblyInfo> targets = collect(vs, info -> true);
      // mark is inert here: nothing is stamped, so every target keeps the one it has
      int seeded = seedAll(vs, null, targets, false, false);

      // the one re-seed that calls seedDensitySize; a restore, Modernize and Revert do not
      for(VSAssemblyInfo info : targets) {
         info.seedDensitySize(VizContext.of(info));
      }

      // an unmarked slider keeps the body it has
      restoreContainedSliders(marked(vs));
      keepOnBottomTabs(vs);
      return seeded;
   }

   /**
    * An expanded slider in a selection container stores its body, which a re-seed's padding or
    * lane moves; store it again as its next expand would. A collapsed one keeps its lane.
    */
   private static void restoreContainedSliders(List<VSAssemblyInfo> targets) {
      for(VSAssemblyInfo info : targets) {
         if(!(info instanceof TimeSliderVSAssemblyInfo slider) || slider.isHidden() ||
            !slider.isInSelectionContainer())
         {
            continue;
         }

         int height = slider.getVizMark() != null ? slider.getSliderBodyHeight() :
            slider.getListHeight() * AssetUtil.defh + slider.getTitleHeight();
         slider.setPixelSize(new Dimension(slider.getPixelSize().width, height));
      }
   }

   /**
    * A bottom-tabs strip sits under its children, and a re-seed can alter how tall a child stands
    * on it: a box a size rule resized, or a dropdown's title lane. Re-flush them all.
    */
   private static void keepOnBottomTabs(Viewsheet vs) {
      for(Assembly assembly : vs.getAssemblies(false)) {
         if(!(assembly instanceof TabVSAssembly tab) ||
            !((TabVSAssemblyInfo) tab.getVSAssemblyInfo()).getBottomTabsValue())
         {
            continue;
         }

         TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
         String[] children = tab.getAssemblies();

         if(children == null) {
            continue;
         }

         for(String name : children) {
            if(vs.getAssembly(name) instanceof VSAssembly child) {
               TabVSAssemblyInfo.repositionChildForBottomTabs(
                  tabInfo, child.getVSAssemblyInfo(), child.getPixelSize());
            }
         }
      }
   }

   /**
    * Seeds every target, optionally stamping it first. A transition context may be built only when
    * a mark actually moves: it is what lets a seed replace the measure-to-colour ramp, a value an
    * author can reach, so a density change must not claim it.
    */
   private static int seedAll(Viewsheet vs, VizMark mark, List<VSAssemblyInfo> targets,
                              boolean stamp, boolean transition)
   {
      for(VSAssemblyInfo info : targets) {
         if(stamp) {
            info.setVizMark(mark);
         }

         info.seedChromeDefaults(transition ?
            VizContext.ofTransition(vs, info.getVizMark()) : VizContext.of(info));
      }

      if(!targets.isEmpty()) {
         // seeding rewrote chart colour frames, and a render clones the sheet's shared frame in
         // preference to an assembly's own, so the stale one has to go
         vs.clearSharedFrames();
         vs.clearDimensionColors();
      }

      return targets.size();
   }

   /**
    * Re-resolve an assembly's seeded chrome after its state has been parsed. Restore replaces stored
    * formats and descriptors without consulting the mark, so the chrome that arrives can disagree
    * with the assembly it lands on: a bookmark taken before a Revert would otherwise un-revert it,
    * and one taken before Modernize would leave legacy chrome on a marked assembly.
    *
    * Safe on the mark: most types never write it into state, and the few that serialize their
    * whole info have the mark restored by their caller before this runs, so `info` always carries
    * the live assembly's own mark by the time it gets here regardless of what the blob said.
    * seedChromeDefaults writes DEFAULT tiers and the palette, so a user format the restored state
    * legitimately carried survives untouched. A selection's seed also writes its card inset and a
    * seeded size, each guarded on the author's own value, so a selection marked before those
    * writes existed takes them here, on its first open.
    *
    * Not a transition: the mark has not changed here, so the context carries transition=false and
    * a seed reserved for Modernize and Revert - the measure-to-colour ramp, which replaces the
    * frame outright rather than rewriting defaults under it - does not run on this path.
    *
    * Per-assembly only. The sheet's shared colour frames are cleared once at the end of
    * Viewsheet.parseState, because a render prefers them over an assembly's own.
    *
    * Null-tolerant: a partially constructed assembly can have no info yet.
    */
   public static void reseedAfterRestore(VSAssemblyInfo info) {
      if(info != null) {
         info.seedChromeDefaults(VizContext.ofRestore(info));
      }
   }

   /**
    * reseedAfterRestore for an assembly in its sheet. When the seed changes how tall a bottom-tabs
    * child stands on its strip, the child shifts so its bottom edge stays put. A shift rather than
    * a re-flush, so a child off the strip keeps its distance from it, and one a script placed is
    * left alone.
    */
   public static void reseedRestored(VSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      // measured only on a strip: a sheet's own size can lay it out
      boolean onStrip = info != null && !info.isPositionByScript() &&
         assembly.getViewsheet() != null && TabVSAssemblyInfo.isInBottomTabs(assembly);
      int before = onStrip ?
         TabVSAssemblyInfo.getBottomTabChildHeight(info, assembly.getPixelSize()) : 0;

      reseedAfterRestore(info);

      if(!onStrip) {
         return;
      }

      int dy = before - TabVSAssemblyInfo.getBottomTabChildHeight(info, assembly.getPixelSize());

      if(dy == 0) {
         return;
      }

      Point pos = info.getPixelOffset();

      if(pos != null) {
         info.setPixelOffset(new Point(pos.x, pos.y + dy));
      }

      if(info.getLayoutPosition() != null) {
         info.getLayoutPosition().translate(0, dy);
      }
   }

   /**
    * Whether the sheet, an assembly, a print layout text or an embedded sheet at any depth is
    * MODERN_DARK, i.e. whether a light export would change anything. False for a null sheet.
    */
   public static boolean hasDarkContent(Viewsheet vs) {
      if(vs == null) {
         return false;
      }

      if(isDark(vs.getVSAssemblyInfo())) {
         return true;
      }

      for(Assembly assembly : vs.getAssemblies(false)) {
         if(assembly instanceof Viewsheet child ? hasDarkContent(child) :
            assembly instanceof VSAssembly vsAssembly && isDark(vsAssembly.getVSAssemblyInfo()))
         {
            return true;
         }
      }

      return printLayoutInfos(vs).stream().anyMatch(VizModernizeUtil::isDark);
   }

   /**
    * Gives MODERN_DARK content the MODERN_LIGHT default colours, here and in embedded sheets at any
    * depth, whatever the mark of the sheet around it. Unmarked and light content, sizes, positions
    * and author colours, the assigned dimension colours included, stay as they are.
    *
    * @param copy a clone made for one export, never a live sheet.
    *
    * @return how many infos were changed.
    */
   public static int applyLightForExport(Viewsheet copy) {
      int changed = lighten(copy.getVSAssemblyInfo());
      boolean charts = false;

      for(Assembly assembly : copy.getAssemblies(false)) {
         if(assembly instanceof Viewsheet child) {
            changed += applyLightForExport(child);
         }
         else if(assembly instanceof VSAssembly vsAssembly) {
            int count = lighten(vsAssembly.getVSAssemblyInfo());
            changed += count;
            charts |= count > 0 && vsAssembly.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo;
         }
      }

      for(VSAssemblyInfo info : printLayoutInfos(copy)) {
         changed += lighten(info);
      }

      if(charts) {
         // a render takes the sheet's shared frame before a chart's own
         copy.clearSharedFrames();
      }

      return changed;
   }

   private static int lighten(VSAssemblyInfo info) {
      if(!isDark(info)) {
         return 0;
      }

      if(info instanceof ChartVSAssemblyInfo chart && chart.getVSChartInfo() != null) {
         copyRuntimeFields(chart.getVSChartInfo());
      }

      info.setVizMark(VizMark.MODERN_LIGHT);
      info.reseedColors(VizContext.of(info));
      return 1;
   }

   /**
    * Replaces the runtime fields and axes that the clone of a chart info shares with the original
    * by copies, as the colour seeds and the render write into them.
    */
   private static void copyRuntimeFields(VSChartInfo cinfo) {
      if(cinfo instanceof CandleVSChartInfo candle) {
         copyField(candle.getRTOpenField(), candle::setRTOpenField);
         copyField(candle.getRTCloseField(), candle::setRTCloseField);
         copyField(candle.getRTHighField(), candle::setRTHighField);
         copyField(candle.getRTLowField(), candle::setRTLowField);
      }
      else if(cinfo instanceof GanttVSChartInfo gantt) {
         copyField(gantt.getRTStartField(), gantt::setRTStartField);
         copyField(gantt.getRTEndField(), gantt::setRTEndField);
         copyField(gantt.getRTMilestoneField(), gantt::setRTMilestoneField);
         copyField(gantt.getRTProgressField(), gantt::setRTProgressField);
         copyField(gantt.getRTBaselineStartField(), gantt::setRTBaselineStartField);
         copyField(gantt.getRTBaselineEndField(), gantt::setRTBaselineEndField);
         copyField(gantt.getRTTaskIdField(), gantt::setRTTaskIdField);
         copyField(gantt.getRTPredecessorField(), gantt::setRTPredecessorField);
         copyField(gantt.getRTLinkTypeField(), gantt::setRTLinkTypeField);
         copyField(gantt.getRTLagField(), gantt::setRTLagField);
      }
      else if(cinfo instanceof RelationVSChartInfo relation) {
         copyField(relation.getRTSourceField(), relation::setRTSourceField);
         copyField(relation.getRTTargetField(), relation::setRTTargetField);
      }

      copyAxis(cinfo.getRTAxisDescriptor(), cinfo::setRTAxisDescriptor);
      copyAxis(cinfo.getRTAxisDescriptor2(), cinfo::setRTAxisDescriptor2);

      for(boolean runtime : new boolean[] { false, true }) {
         for(ChartRef ref : cinfo.getBindingRefs(runtime)) {
            if(ref instanceof VSChartRef vsRef) {
               copyAxis(vsRef.getRTAxisDescriptor(), vsRef::setRTAxisDescriptor);
            }
         }
      }
   }

   private static void copyField(ChartRef field, Consumer<VSChartRef> setter) {
      if(field instanceof VSChartRef ref) {
         setter.accept((VSChartRef) ref.clone());
      }
   }

   // a script makes the runtime axis of a field from the axis as drawn, default colours included, and
   // no render writes them again
   private static void copyAxis(AxisDescriptor axis, Consumer<AxisDescriptor> setter) {
      if(axis != null) {
         AxisDescriptor copy = (AxisDescriptor) axis.clone();
         lightenLabel(copy.getAxisLabelTextFormat());

         for(String column : copy.getColumnLabelTextFormatColumns()) {
            lightenLabel(copy.getColumnLabelTextFormat(column));
         }

         setter.accept(copy);
      }
   }

   private static void lightenLabel(CompositeTextFormat label) {
      TextFormat def = label == null ? null : label.getDefaultFormat();

      if(def != null && VSChartChromeDefaults.labelColor(VizContext.of(VizMark.MODERN_DARK))
         .equals(def.getColor()))
      {
         def.setColor(VSChartChromeDefaults.labelColor(VizContext.of(VizMark.MODERN_LIGHT)));
      }
   }

   private static boolean isDark(VSAssemblyInfo info) {
      return info != null && info.getVizMark() == VizMark.MODERN_DARK;
   }

   /** The infos of the texts and images that only the print layout's header and footer hold. */
   private static List<VSAssemblyInfo> printLayoutInfos(Viewsheet vs) {
      LayoutInfo layouts = vs.getLayoutInfo();
      PrintLayout layout = layouts == null ? null : layouts.getPrintLayout();

      if(layout == null) {
         return List.of();
      }

      List<VSAssemblyInfo> infos = new ArrayList<>();

      // the header's and footer's items are not in getVSAssemblyLayouts()
      for(List<VSAssemblyLayout> items : Arrays.asList(
         layout.getHeaderLayouts(), layout.getFooterLayouts(), layout.getVSAssemblyLayouts()))
      {
         for(VSAssemblyLayout item : items == null ? List.<VSAssemblyLayout>of() : items) {
            if(item instanceof VSEditableAssemblyLayout editable) {
               infos.add(editable.getInfo());
            }
         }
      }

      return infos;
   }

   /** The unmarked half of the sheet's own content. Modernize's targets. */
   private static List<VSAssemblyInfo> unmarked(Viewsheet vs) {
      return collect(vs, info -> info.getVizMark() == null);
   }

   /** The marked half of the sheet's own content. Revert's targets - the same traversal inverted. */
   private static List<VSAssemblyInfo> marked(Viewsheet vs) {
      return collect(vs, info -> info.getVizMark() != null);
   }

   /**
    * The sheet's own info, every matching assembly of its own, and every matching
    * embedded-viewsheet container of its own. Assemblies belonging to an embedded viewsheet are
    * skipped: they are another asset's content, and this sheet has no business writing to them.
    */
   private static List<VSAssemblyInfo> collect(Viewsheet vs, Predicate<VSAssemblyInfo> test) {
      List<VSAssemblyInfo> targets = new ArrayList<>();

      addIf(targets, vs.getVSAssemblyInfo(), test);

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(!(assembly instanceof VSAssembly)) {
            continue;
         }

         VSAssemblyInfo info = ((VSAssembly) assembly).getVSAssemblyInfo();

         if(info != null && !info.isEmbedded()) {
            addIf(targets, info, test);
         }
      }

      // getAssemblies(true) flattens embedded-viewsheet containers away: the collector recurses into
      // a Viewsheet-typed child and never adds it (Viewsheet.java:3246-3263). The containers are this
      // sheet's own content, so collect them from the direct children; their children belong to the
      // embedded asset and stay excluded by the isEmbedded() test above.
      for(Assembly assembly : vs.getAssemblies(false)) {
         if(assembly instanceof Viewsheet) {
            addIf(targets, ((Viewsheet) assembly).getVSAssemblyInfo(), test);
         }
      }

      return targets;
   }

   private static void addIf(List<VSAssemblyInfo> targets, VSAssemblyInfo info,
                             Predicate<VSAssemblyInfo> test)
   {
      if(info != null && test.test(info)) {
         targets.add(info);
      }
   }
}
