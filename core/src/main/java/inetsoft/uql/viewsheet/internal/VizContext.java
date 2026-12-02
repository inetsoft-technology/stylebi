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

import inetsoft.uql.viewsheet.Viewsheet;

/**
 * The resolved modern-visualization state a value resolver should answer against. Immutable, and
 * built in one of four ways so that the SreeEnv reads live here rather than in every resolver.
 *
 * of(VSAssemblyInfo) and of(VizMark) are now the primary factories: render-time reads resolve their
 * context from the assembly's own provenance mark, not from the org gate. ofGate() remains only for
 * the sites that have no assembly in scope to resolve a mark from.
 *
 * Never null: callers must pass one of the factories' results, never a null reference.
 */
public final class VizContext {
   private static final String DENSE = "dense";
   /**
    * Legacy on every axis. For report charts, which have no viewsheet and no mark. No factory may
    * return this instance for a viewsheet chart: descriptor font lines compare identity against it
    * to mean "is a viewsheet chart."
    */
   public static final VizContext LEGACY = new VizContext(false, false, DENSE);

   private VizContext(boolean modern, boolean dark, String density) {
      this(modern, dark, density, false);
   }

   private VizContext(boolean modern, boolean dark, String density, boolean transition) {
      this(modern, dark, density, transition, false);
   }

   private VizContext(boolean modern, boolean dark, String density, boolean transition,
                      boolean restore)
   {
      this.modern = modern;
      this.dark = dark;
      this.density = density;
      this.transition = transition;
      this.restore = restore;
   }

   /**
    * The context a state or bookmark restore seeds under: what of(info) gives, additionally flagged
    * as a restore. A restored legacy asset carries what its author saved, so a seed that writes a
    * legacy default on creation must leave a stored value alone here (see
    * VSObjectChromeDefaults.holdsModernBorder).
    */
   public static VizContext ofRestore(VSAssemblyInfo info) {
      VizContext ctx = of(info);
      return new VizContext(ctx.modern, ctx.dark, ctx.density, false, true);
   }

   /**
    * Whether a legacy-branch seed write should leave the value that is already stored. True only
    * on a legacy restore, and only when something is stored that no modern seed wrote: the legacy
    * write exists to put the classic value back over a modern one (a bookmark taken before a
    * Revert), never to replace what an older asset saved. Creation, Modernize and Revert are not
    * restores and always write. The same rule as VSAssemblyInfo.writesBorderColor, for the values
    * that are not border colours.
    *
    * @param current     the stored value, null if there is none (nothing to keep).
    * @param modernSeeds the values a modern seed writes in this slot; a stored value equal to one
    *                    of them is modern chrome the legacy write may replace.
    */
   public boolean keepsStored(Object current, Object... modernSeeds) {
      if(!restore || modern || transition || current == null) {
         return false;
      }

      for(Object seed : modernSeeds) {
         if(current.equals(seed)) {
            return false;
         }
      }

      return true;
   }

   /**
    * The org gate as it stands. Equivalent to the predicates each resolver used to evaluate itself.
    */
   public static VizContext ofGate() {
      boolean modern = VSDensityDefaults.isModern();
      return new VizContext(modern, VSDensityDefaults.isDark(modern), VSDensityDefaults.mode());
   }

   /**
    * The context an assembly's own provenance implies. Null, or an unmarked assembly, reads legacy.
    */
   public static VizContext of(VSAssemblyInfo info) {
      VizMark mark = info == null ? null : info.getVizMark();
      boolean modern = mark != null;
      return new VizContext(modern, modern && mark == VizMark.MODERN_DARK, densityOf(info));
   }

   /**
    * The context a mark implies. The org gate does not appear: it is a creation-time switch that
    * decides what a new assembly is stamped with, and the mark decides how a stamped one renders.
    * Closing the gate therefore reverts nothing that resolves through here - the per-dashboard
    * Revert action is the only route back. Density still comes from the org: the mark decides
    * whether an assembly honours density, not which density is in force.
    *
    * The viz-shell / viz-shell-dark shell body classes still follow the gate, so a marked assembly
    * in a gate-off org sits in an unthemed shell. Chart tooltips and inline SVG follow the mark;
    * AbstractChartInfo.getTooltipStyle reads the gate only for a chart info no assembly owns.
    */
   public static VizContext of(VizMark mark) {
      boolean modern = mark != null;
      return new VizContext(modern, modern && mark == VizMark.MODERN_DARK, VSDensityDefaults.mode());
   }

   /**
    * The density in force for an assembly: its dashboard's own value, or the org's. Walks to the
    * outermost sheet, so an embedded asset's content takes the page's density rather than its own -
    * deliberately unlike the mark, which VizModernizeUtil.collect() leaves to the embedded asset.
    */
   private static String densityOf(VSAssemblyInfo info) {
      // getViewsheet() is the PARENT, so a sheet's own info resolves the org's density rather than
      // that sheet's. Harmless while ViewsheetVSAssemblyInfo.seedChromeDefaults reads only
      // ctx.modern, and every real density reader is on an assembly info that has its sheet set -
      // but anything density-derived seeded onto the sheet's own info needs ofTransition instead.
      Viewsheet vs = info == null ? null : info.getViewsheet();

      for(Viewsheet parent; vs != null && (parent = vs.getViewsheet()) != null; vs = parent) {
      }

      return vs == null ? VSDensityDefaults.mode() : VSDensityDefaults.mode(vs.getViewsheetInfo());
   }

   /**
    * The context a Modernize or Revert runs under: what of(mark) gives, additionally flagged as a
    * mark transition. A seed that replaces a value an author can reach - the measure-to-colour
    * ramp - may run only here, because every other route into seedChromeDefaults (creation, and
    * reseedAfterRestore on every state and bookmark restore) would replace a deliberate choice.
    * The sheet is a parameter because seeding writes control heights, which are density-derived.
    */
   public static VizContext ofTransition(Viewsheet vs, VizMark mark) {
      boolean modern = mark != null;
      String density = vs == null ?
         VSDensityDefaults.mode() : VSDensityDefaults.mode(vs.getViewsheetInfo());
      return new VizContext(modern, modern && mark == VizMark.MODERN_DARK, density, true);
   }

   /** Whether modern chrome applies. */
   public final boolean modern;
   /** Whether the dark palette applies. Never true without modern. */
   public final boolean dark;
   /** The active density mode: dense, compact or comfortable. Meaningful only when modern. */
   public final String density;
   /**
    * Whether this context was built for a Modernize or a Revert. False everywhere else, including
    * creation and restore, which reach the same seed hook without the mark having changed.
    */
   public final boolean transition;
   /**
    * Whether this context was built for a state or bookmark restore. False for creation, Modernize
    * and Revert.
    */
   public final boolean restore;
}
