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

import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.web.portal.ShellDarkMode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.security.Principal;

/**
 * The "Follow portal" theme of a dashboard (vizTheme = follow). A Follow dashboard is stored in
 * one canonical state, MODERN_LIGHT; a viewer's or author's runtime copy is stamped with the mark
 * of that user's shell appearance. Only infos that already carry a mark move, so a classic
 * assembly stays classic and an embedded dashboard's content keeps its own mark.
 */
public final class FollowPortal {
   /**
    * Entry property set by the interactive open (the portal viewer and the composer), and by
    * nothing else: the scheduler, mail and export services open dashboards too and must not stamp.
    */
   public static final String OPEN_PROPERTY = "_followPortal";

   /**
    * Values of {@link #OPEN_PROPERTY}: the appearance the caller already resolved in the user's own
    * organization. Plain "true" asks the engine to resolve it for the opening user.
    */
   public static final String OPEN_DARK = "dark";
   public static final String OPEN_LIGHT = "light";

   private FollowPortal() {
   }

   private static final Logger LOG = LoggerFactory.getLogger(FollowPortal.class);

   /**
    * Whether the dashboard follows the viewer's portal appearance.
    */
   public static boolean isFollow(Viewsheet vs) {
      ViewsheetInfo info = vs == null ? null : vs.getViewsheetInfo();
      return info != null && info.isVizThemeFollow();
   }

   /**
    * The mark of the user's shell appearance: dark when {@link ShellDarkMode#isDark} says so
    * (a custom theme or Custom CSS is never dark), else light.
    */
   public static VizMark effectiveMark(Principal user) {
      try {
         boolean themed = ShellDarkMode.isPortalThemed(
            CustomThemesManager.getManager(), SecurityEngine.getSecurity().getSecurityProvider(),
            OrganizationManager.getInstance().getCurrentOrgID());
         return effectiveMark(user, themed);
      }
      catch(RuntimeException e) {
         // the canonical light state is always safe to show
         LOG.debug("Could not resolve the shell appearance, using light", e);
         return VizMark.MODERN_LIGHT;
      }
   }

   /**
    * As {@link #effectiveMark(Principal)}, resolved in the user's own organization and not in that
    * of the thread, which a restore can run on (another node, a globally visible dashboard opened
    * under the default organization). The thread's principal is the user's while it is resolved.
    */
   public static VizMark effectiveMarkOfUser(Principal user) {
      Principal previous = ThreadContext.getContextPrincipal();

      if(user == null || previous == user) {
         return effectiveMark(user);
      }

      ThreadContext.setContextPrincipal(user);

      try {
         return effectiveMark(user);
      }
      finally {
         ThreadContext.setContextPrincipal(previous);
      }
   }

   /**
    * As above for a caller that knows whether a custom theme is applied. Custom CSS is looked up in
    * the organization of the thread.
    */
   public static VizMark effectiveMark(Principal user, boolean customThemeApplied) {
      return ShellDarkMode.isDark(user, customThemeApplied) ?
         VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
   }

   /**
    * The page-level dark class a viewer shows for the dashboard: for a Follow dashboard the theme
    * it is showing (its runtime mark), for any other dashboard the org's dark setting.
    */
   public static boolean pageDark(Viewsheet vs, boolean orgDark) {
      return isFollow(vs) ? vs.getVSAssemblyInfo().getVizMark() == VizMark.MODERN_DARK : orgDark;
   }

   /**
    * Stamp the runtime copy of a Follow dashboard with the user's effective mark. Does nothing for
    * a dashboard that is not Follow or when there is no user. Returns how many infos moved.
    */
   public static int stamp(Viewsheet vs, Principal user) {
      return stamp(vs, user, false);
   }

   /**
    * As above. With keepLight (a design session that can write the sheet) a stamp that moves a
    * sheet to dark first remembers the stored light state, see {@link #canonical}.
    */
   public static int stamp(Viewsheet vs, Principal user, boolean keepLight) {
      // checked first: nothing else needs the shell appearance resolved
      if(user == null || !isFollow(vs)) {
         return 0;
      }

      return stamp(vs, effectiveMark(user), keepLight);
   }

   /**
    * Stamp with the given mark; with keepLight, a move to dark remembers the stored light state.
    */
   public static int stamp(Viewsheet vs, VizMark mark, boolean keepLight) {
      if(keepLight && isFollow(vs) && mark == VizMark.MODERN_DARK &&
         VizModernizeUtil.hasMarkedOtherThan(vs, mark))
      {
         String light = xml(vs);
         int moved = stamp(vs, mark);
         // the open flow copies the sheet format into every assembly after the stamp, take the base
         // after the same step so it is not mistaken for an edit
         vs.updateCSSFormat(null, null);
         vs.getViewsheetInfo().setFollowSnapshot(new Snapshot(light, xml(vs)));
         return moved;
      }

      return stamp(vs, mark);
   }

   /**
    * Stamp the runtime copy of a Follow dashboard with the given mark (null does nothing).
    */
   public static int stamp(Viewsheet vs, VizMark mark) {
      if(mark == null || !isFollow(vs)) {
         return 0;
      }

      return VizModernizeUtil.applyMarkToMarked(vs, mark);
   }

   /**
    * Whether a Follow dashboard is showing a look other than the canonical light one, so that an
    * export, print or email of it must be drawn from {@link #toCanonicalLight}. False for any
    * other dashboard: an Always dark one exports dark, an Always light one light.
    */
   public static boolean needsCanonicalLight(Viewsheet vs) {
      return isFollow(vs) && VizModernizeUtil.hasMarkedOtherThan(vs, VizMark.MODERN_LIGHT);
   }

   /**
    * Bring a private copy of a Follow dashboard (an export's, never a live sheet) to the canonical
    * light state, as a scheduled run draws it. Does nothing to any other dashboard. Returns how
    * many infos moved.
    */
   public static int toCanonicalLight(Viewsheet copy) {
      if(!isFollow(copy)) {
         return 0;
      }

      int moved = VizModernizeUtil.applyMarkToMarked(copy, VizMark.MODERN_LIGHT);
      VizModernizeUtil.restoreStoredLight(copy);
      // a view run under the dark mark left formats in the items of a selection list or tree (and
      // of an input list) that the mark move does not rewrite: only their dark ink goes, so fonts
      // and everything else stay as the stored file has them (Bug #85409)
      VizModernizeUtil.lightenItemInk(copy);
      return moved;
   }

   /**
    * The sheet written from the stored light state and the current sheet, see {@link FollowMerge}.
    * Null when this copy has no snapshot or anything fails; the caller then re-seeds.
    */
   private static Viewsheet merged(Viewsheet vs, Viewsheet reseeded) {
      if(!(vs.getViewsheetInfo().getFollowSnapshot() instanceof Snapshot snap)) {
         return null;
      }

      try {
         Element light = Tool.parseXML(new StringReader(snap.light)).getDocumentElement();
         Element dark = Tool.parseXML(new StringReader(snap.dark)).getDocumentElement();
         // an assembly added since the stamp was created under the dark mark
         VizModernizeUtil.refreshLightDefaults(reseeded, FollowMerge.assemblyNames(dark), () -> {
            try {
               Viewsheet host = new Viewsheet();
               host.parseXML(light);
               return host;
            }
            catch(Exception e) {
               LOG.debug("Could not read the stored light state", e);
               return null;
            }
         });
         Element current = Tool.parseXML(new StringReader(xml(vs))).getDocumentElement();
         Element seeded = Tool.parseXML(new StringReader(xml(reseeded))).getDocumentElement();
         Viewsheet out = new Viewsheet();
         out.parseXML(FollowMerge.merge(light, dark, current, seeded));
         return out;
      }
      catch(Exception e) {
         LOG.debug("Could not merge the stored light state", e);
         return null;
      }
   }

   private static String xml(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      vs.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private record Snapshot(String light, String dark) implements java.io.Serializable {
   }

   /**
    * The sheet to write for a design asset or an auto-save: the sheet itself unless it is a
    * Follow dashboard holding a mark other than MODERN_LIGHT, otherwise a clone brought back to
    * the canonical light state. The live sheet is never modified, so a stamped Composer copy
    * keeps its look.
    */
   public static Viewsheet canonical(Viewsheet vs) {
      // a copy that was stamped for a dark shell is written from the stored light state even when
      // nothing carries a dark mark any more: the look values the stamp wrote outlive a mark
      boolean stamped = isFollow(vs) && vs.getViewsheetInfo().getFollowSnapshot() != null;

      if(!isFollow(vs) ||
         !stamped && !VizModernizeUtil.hasMarkedOtherThan(vs, VizMark.MODERN_LIGHT))
      {
         return vs;
      }

      Viewsheet copy = vs.clone();

      // Viewsheet.clone() returns null on failure, never fail the save for it
      if(copy == null) {
         return vs;
      }

      VizModernizeUtil.applyMarkToMarked(copy, VizMark.MODERN_LIGHT);
      VizModernizeUtil.restoreStoredLight(copy);
      if(stamped) {
         // as the open flow did for the stored light state
         copy.updateCSSFormat(null, null);
      }

      // a seed does not undo every default the dark stamp wrote (a format's defined flags), so
      // what the author did not change since the stamp is taken from the stored light state, and
      // only a place the author changed keeps the re-seeded value
      Viewsheet merged = merged(vs, copy);
      return merged != null ? merged : copy;
   }
}
