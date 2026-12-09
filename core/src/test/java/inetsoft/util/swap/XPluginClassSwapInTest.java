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
package inetsoft.util.swap;

import inetsoft.test.*;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83626, rows of a Java serialized swappable list that hold a class defined by a tabular
 * plugin class loader (BaseJsonTable.RawTimestamp/RawDate/RawTime) could not be read back, since
 * the default deserialization resolves classes with the loader of the swap code, which can't see
 * the plugin classes. The list owner now supplies its own loader.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@Tag("core")
class XPluginClassSwapInTest {
   @Test
   void pluginClassIsReadBackFromSwappedFragment(@TempDir Path dir) throws Exception {
      try(URLClassLoader loader = createPluginLoader(dir)) {
         Class<?> cls = loader.loadClass("PluginValue");
         assertNotSame(getClass().getClassLoader(), cls.getClassLoader());
         assertThrows(ClassNotFoundException.class,
                      () -> Class.forName("PluginValue", false, getClass().getClassLoader()));

         XObjectFragment<Object> fragment =
            new XObjectFragment<>((char) 10, (char) 100, null, loader);

         for(int i = 0; i < 5; i++) {
            Map<String, Object> row = new Object2ObjectLinkedOpenHashMap<>();
            row.put("c", cls.getConstructor(String.class).newInstance("raw" + i));
            fragment.add(row);
         }

         fragment.complete();
         assertTrue(fragment.swap(), "fragment was not swapped");
         assertFalse(fragment.isValid(), "fragment is still in memory");

         try {
            @SuppressWarnings("unchecked")
            Map<String, Object> row = (Map<String, Object>) fragment.getSafely(3);
            Object val = row.get("c");
            assertSame(cls, val.getClass(), "value was not restored with the plugin class");
            assertEquals("raw3", val.toString());
         }
         finally {
            fragment.dispose();
         }
      }
   }

   @Test
   void pluginClassIsReadBackFromSwappableList(@TempDir Path dir) throws Exception {
      try(URLClassLoader loader = createPluginLoader(dir)) {
         Class<?> cls = loader.loadClass("PluginValue");
         XSwappableObjectList<Object> list = new XSwappableObjectList<>(null, loader);

         for(int i = 0; i < 5; i++) {
            list.add(cls.getConstructor(String.class).newInstance("v" + i));
         }

         list.complete();

         // swap out the fragment the list created, which must carry the owner's loader
         java.lang.reflect.Field field = XSwappableObjectList.class.getDeclaredField("fragments");
         field.setAccessible(true);
         XObjectFragment<?> fragment = ((XObjectFragment<?>[]) field.get(list))[0];
         assertTrue(fragment.swap(), "fragment was not swapped");
         assertFalse(fragment.isValid(), "fragment is still in memory");

         try {
            assertEquals("v4", list.get(4).toString());
            assertSame(cls, list.get(4).getClass());
         }
         finally {
            list.dispose();
         }
      }
   }

   @Test
   void coreClassesStillResolveWithoutOwnerLoader() {
      XObjectFragment<Object> fragment = new XObjectFragment<>((char) 10, (char) 100, null);
      fragment.add(java.sql.Timestamp.valueOf("2024-01-01 00:00:00"));
      fragment.complete();
      assertTrue(fragment.swap(), "fragment was not swapped");

      try {
         assertEquals(java.sql.Timestamp.valueOf("2024-01-01 00:00:00"), fragment.getSafely(0));
      }
      finally {
         fragment.dispose();
      }
   }

   /**
    * Compile a Serializable class into a directory that only a child loader can see.
    */
   private static URLClassLoader createPluginLoader(Path dir) throws Exception {
      Path src = dir.resolve("PluginValue.java");
      Files.writeString(src,
         "public class PluginValue implements java.io.Serializable {\n" +
         "  private final String s;\n" +
         "  public PluginValue(String s) { this.s = s; }\n" +
         "  public String toString() { return s; }\n" +
         "}\n");
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      assertNotNull(compiler, "no JDK compiler available");
      assertEquals(0, compiler.run(null, null, null, src.toString()));
      return new URLClassLoader(new URL[] { dir.toUri().toURL() },
                                ClassLoader.getPlatformClassLoader());
   }
}
