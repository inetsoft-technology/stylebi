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
package inetsoft.report.composition.execution;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85033: a light export draws from a private view of the sandbox, whose constructor treats
 * every field by hand. A field it misses is empty in the view and is lost in the file, silently.
 */
@Tag("core")
class ViewsheetSandboxExportViewFieldsTest {
   @Test
   void theExportViewKnowsEveryField() {
      Set<String> actual = Arrays.stream(ViewsheetSandbox.class.getDeclaredFields())
         .filter(field -> !Modifier.isStatic(field.getModifiers()) && !field.isSynthetic())
         .map(field -> field.getName())
         .collect(Collectors.toCollection(TreeSet::new));
      List<String> known = new ArrayList<>();
      known.addAll(SHARED);
      known.addAll(COPIED);
      known.addAll(FRESH);
      assertEquals(new TreeSet<>(known).size(), known.size(), "a field is in two lists");

      Set<String> added = new TreeSet<>(actual);
      known.forEach(added::remove);
      Set<String> removed = new TreeSet<>(known);
      removed.removeAll(actual);

      assertEquals(Set.of(), added, """
         New field in ViewsheetSandbox. Decide what the view of a light export needs, in the \
         private constructor ViewsheetSandbox(source, root, vs), then add the field to a list here:
         SHARED: the same object, for what the export and the viewer must both see change, and for \
         a record about something shared, such as the parameters.
         COPIED: starts with the viewer's value, for what was read or done so far, such as query \
         data and its read times.
         FRESH: starts empty, for what depends on the look (graphs, view tables, images), and for \
         running work and results of one export.
         If it depends on the parameters, see dropDataOfOldVariables() too.
         """);
      assertEquals(Set.of(), removed, "not in ViewsheetSandbox any more, remove it here");
   }

   private static final List<String> SHARED = List.of(
      "entry", "inheritedVars", "myvars", "parentVsIds", "pviewsheet", "thisLock", "user", "vmode",
      "wbox");

   // a single value, such as a flag or the opened bookmark, is copied by assigning it
   private static final List<String> COPIED = List.of(
      "binding", "cancelTs", "dKeyMap", "dmap", "execTS", "exportSkippedScript", "fgens", "fmap",
      "ifiltering", "initScope", "isSafariOniOS", "lastOnInit", "limitInfos", "limitMessages", "mvDisabled",
      "nolimit", "normalColumns", "oid", "onLoadExeced", "openedBookmark", "outputMaxRows",
      "parametersApplied",
      "parametersAppliedAssemblies", "readTimes", "rid", "scheduleInfo", "scope",
      "scriptChangedFormSet", "selectionTS", "tmap", "touchTS", "vset");

   private static final List<String> FRESH = List.of(
      "activeTempAssemblies", "bmap", "cardFailures", "dataFreshness", "delayedVisibilityAssemblies", "disposed",
      "exportDepth", "exportFailedAssemblies", "exportFormat", "exportLoadFailure",
      "exportScriptError", "exportSource", "flyoverCancelled",
      "flyoverLocks", "flyoverRequests", "flyoverRunning", "graphLocks", "images", "metarep",
      "mvLock", "needRefresh", "outputNullToZero", "painters", "pairs", "qmgrs", "queryMgr",
      "refreshing", "root", "scopeLock", "vs");
}
