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
import inetsoft.util.Tool;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.web.portal.ShellDarkMode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    * (a custom theme is never dark), else light.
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
    * As above for a caller that knows whether a custom theme is applied.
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
         vs.getViewsheetInfo().setFollowSnapshot(new Snapshot(light, normalize(xml(vs))));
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

   private static Viewsheet storedLight(Viewsheet vs) {
      if(!(vs.getViewsheetInfo().getFollowSnapshot() instanceof Snapshot snap) ||
         !snap.dark.equals(normalize(xml(vs))))
      {
         return null;
      }

      try {
         Viewsheet stored = new Viewsheet();
         stored.parseXML(Tool.parseXML(new StringReader(snap.light)).getDocumentElement());
         return stored;
      }
      catch(Exception e) {
         LOG.debug("Could not restore the stored light state", e);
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

   // the save time is not a change of the sheet
   private static String normalize(String xml) {
      return xml.replaceFirst(" modified=\"\\d*\"", "");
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
      if(!isFollow(vs) || !VizModernizeUtil.hasMarkedOtherThan(vs, VizMark.MODERN_LIGHT)) {
         return vs;
      }

      // nothing changed since the stamp: the file is exactly what was loaded. Re-seeding a dark
      // copy back to light cannot give that, because a seed does not undo every default it wrote
      Viewsheet stored = storedLight(vs);

      if(stored != null) {
         return stored;
      }

      Viewsheet copy = vs.clone();

      // Viewsheet.clone() returns null on failure, never fail the save for it
      if(copy == null) {
         return vs;
      }

      VizModernizeUtil.applyMarkToMarked(copy, VizMark.MODERN_LIGHT);
      VizModernizeUtil.restoreStoredLight(copy);
      return copy;
   }
}
