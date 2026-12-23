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
package inetsoft.test;

import inetsoft.report.TableDataPath;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.lang.ref.Reference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.List;

/**
 * Every value that decides how a viewsheet looks (marks, formats, sizes, chart descriptors, frames
 * and fields, the runtime ones included), as path and value, so that two looks can be compared.
 * Reads the fields, so a value no XML carries is seen too.
 */
public final class LookDump {
   private LookDump() {
   }

   public static Map<String, String> of(Viewsheet vs) {
      Map<String, String> out = new TreeMap<>();
      new Walk(out).sheet("", vs);
      return out;
   }

   public static Map<String, String> of(VSAssemblyInfo info) {
      Map<String, String> out = new TreeMap<>();
      new Walk(out).value("", info);
      return out;
   }

   /** The entries that differ, as path: first / second. */
   public static List<String> diff(Map<String, String> first, Map<String, String> second) {
      Set<String> paths = new TreeSet<>(first.keySet());
      paths.addAll(second.keySet());
      return paths.stream()
         .filter(path -> !Objects.equals(first.get(path), second.get(path)))
         .map(path -> path + ": " + first.get(path) + " / " + second.get(path)).toList();
   }

   /** Drops what a sandbox and its embedded ones have drawn, so that they draw it again. */
   public static void forgetDrawn(ViewsheetSandbox root) {
      for(ViewsheetSandbox box : root.getSandboxes()) {
         ((Map<?, ?>) ReflectionTestUtils.getField(box, "pairs")).clear();
         DataMap data = (DataMap) ReflectionTestUtils.getField(box, "dmap");
         data.keys().forEach(name -> data.remove(name, DataMap.VSTABLE));
      }
   }

   private static final class Walk {
      private Walk(Map<String, String> out) {
         this.out = out;
      }

      private void sheet(String path, Viewsheet vs) {
         root(path + "/sheet", vs.getVSAssemblyInfo());
         root(path + "/shared", vs.getSharedFrames().values());
         root(path + "/layout", vs.getLayoutInfo());

         for(inetsoft.uql.asset.Assembly assembly : vs.getAssemblies(false)) {
            String child = path + "/" + assembly.getName();

            if(assembly instanceof Viewsheet embedded) {
               sheet(child, embedded);
            }
            else {
               root(child, ((VSAssembly) assembly).getVSAssemblyInfo());
            }
         }
      }

      /** Shared values are listed for each root, so the order of the assemblies does not matter. */
      private void root(String path, Object value) {
         seen.clear();
         value(path, value);
      }

      private void value(String path, Object value) {
         if(value == null || SKIPPED.stream().anyMatch(type -> type.isInstance(value))) {
            return;
         }

         if(value instanceof Color color) {
            out.put(path, Integer.toHexString(color.getRGB()));
         }
         else if(value instanceof Font || value instanceof Insets || value instanceof Dimension ||
            value instanceof Point || value instanceof CharSequence || value instanceof Number ||
            value instanceof Boolean || value instanceof Character || value instanceof Enum)
         {
            out.put(path, value.toString());
         }
         else if(seen.add(value)) {
            children(path, value);
         }
      }

      private void children(String path, Object value) {
         if(value.getClass().isArray()) {
            for(int i = 0; i < Array.getLength(value); i++) {
               value(path + "[" + i + "]", Array.get(value, i));
            }
         }
         else if(value instanceof Map<?, ?> map) {
            for(Map.Entry<?, ?> entry : map.entrySet()) {
               // the sheet's own format, copied here for the CSS by every export
               if(VSAssemblyInfo.SHEETPATH.equals(entry.getKey())) {
                  continue;
               }

               // several paths of a calendar print the same
               String key = entry.getKey() instanceof TableDataPath cell ?
                  cell.getType() + "," + cell.getLevel() + "," + Arrays.toString(cell.getPath()) :
                  String.valueOf(entry.getKey());
               value(path + "{" + key + "}", entry.getValue());
            }
         }
         else if(value instanceof Collection<?> values) {
            int i = 0;

            for(Object item : values) {
               value(path + "[" + i++ + "]", item);
            }
         }
         else if(value.getClass().getName().startsWith("inetsoft.")) {
            fields(path, value);
         }
      }

      private void fields(String path, Object value) {
         for(Class<?> type = value.getClass(); type != Object.class; type = type.getSuperclass()) {
            for(Field field : type.getDeclaredFields()) {
               if(field.getName().equals("lastAccess") || field.getName().equals("lastModified")) {
                  continue;
               }

               // a format's reference back to its owner is only set once it is read
               if(!Modifier.isStatic(field.getModifiers()) && field.getType() != FormatInfo.class ||
                  type == VSAssemblyInfo.class)
               {
                  try {
                     field.setAccessible(true);
                     value(path + "." + field.getName(), field.get(value));
                  }
                  catch(IllegalAccessException ex) {
                     throw new IllegalStateException(ex);
                  }
               }
            }
         }
      }

      private final Map<String, String> out;
      private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
   }

   // back references, data and what never decides a look
   private static final List<Class<?>> SKIPPED = List.of(
      Viewsheet.class, Worksheet.class, VSAssembly.class, Reference.class, java.text.Format.class,
      inetsoft.util.css.CSSDictionary.class, inetsoft.util.css.CSSParameter.class,
      inetsoft.util.swap.XSwapper.class,
      inetsoft.report.composition.execution.AssetQuerySandbox.class,
      inetsoft.uql.VariableTable.class, inetsoft.uql.asset.AssetEntry.class,
      java.util.concurrent.locks.Lock.class,
      inetsoft.uql.viewsheet.internal.ChartTree.class,
      inetsoft.uql.viewsheet.internal.CrosstabTree.class,
      inetsoft.uql.viewsheet.internal.richtitle.ResolvedTitleCache.class);
}
