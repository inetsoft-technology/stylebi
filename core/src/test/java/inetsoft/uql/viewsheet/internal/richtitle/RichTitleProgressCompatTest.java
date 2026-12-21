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

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.web.WebConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Gallery patterns resolve to the recorded JSON; -DrichTitle.recordGolden=true records it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressCompatTest {
   private static final String GOLDEN = "gallery-resolved-golden.json";
   private static final String[] FILES = { "gallery-s1.xml", "gallery-s3.xml" };
   private static final String[] PATTERNS = { "A", "B", "C", "D" };
   private static final int[] WIDTHS = { 480, 200 };

   private final ObjectMapper mapper = new WebConfig().objectMapper();

   @Test
   void everyGalleryPatternResolvesAsRecorded() throws Exception {
      ObjectNode actual = resolveAll();

      if(Boolean.getBoolean("richTitle.recordGolden")) {
         record(actual);
      }

      JsonNode golden = golden();
      assertEquals(new TreeSet<>(names(golden)), new TreeSet<>(names(actual)),
                   "the golden file holds every case");

      for(String name : names(actual)) {
         assertEquals(golden.get(name), actual.get(name), name);
      }
   }

   private ObjectNode resolveAll() throws Exception {
      ObjectNode all = mapper.createObjectNode();

      for(String file : FILES) {
         for(String pattern : PATTERNS) {
            for(int width : WIDTHS) {
               for(boolean dark : new boolean[] { false, true }) {
                  RichTitle rt = RichTitleFixtures.pattern(file, pattern);
                  ResolvedRichTitle resolved = RichTitleResolver.resolve(
                     rt, format(), null, width, 0, 0, dark, new FakeTextMeasurer());
                  // through text, as the server sends it
                  JsonNode json = mapper.readTree(mapper.writeValueAsString(resolved));
                  all.set(file + "/" + pattern + "/" + width + "/" + (dark ? "dark" : "light"),
                          json);
               }
            }
         }
      }

      return all;
   }

   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private JsonNode golden() throws Exception {
      if(Boolean.getBoolean("richTitle.recordGolden")) {
         return mapper.readTree(Files.readString(goldenPath(), StandardCharsets.UTF_8));
      }

      try(InputStream in = RichTitleProgressCompatTest.class.getResourceAsStream(GOLDEN)) {
         assertNotNull(in, GOLDEN + " is missing");
         return mapper.readTree(in);
      }
   }

   private void record(ObjectNode actual) throws Exception {
      DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
      DefaultPrettyPrinter printer = new DefaultPrettyPrinter()
         .withObjectIndenter(indenter).withArrayIndenter(indenter);
      String text = mapper.writer(printer).writeValueAsString(sorted(actual)) + "\n";
      Files.writeString(goldenPath(), text, StandardCharsets.UTF_8);
   }

   private static Path goldenPath() {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      return Path.of(basedir, "src", "test", "resources", "inetsoft", "uql", "viewsheet",
                     "internal", "richtitle", GOLDEN);
   }

   // a copy with every object's keys in order, so the file diffs cleanly
   private JsonNode sorted(JsonNode node) {
      if(node.isObject()) {
         ObjectNode copy = mapper.createObjectNode();

         for(String name : new TreeSet<>(names(node))) {
            copy.set(name, sorted(node.get(name)));
         }

         return copy;
      }

      if(node.isArray()) {
         ArrayNode copy = mapper.createArrayNode();
         node.forEach(item -> copy.add(sorted(item)));
         return copy;
      }

      return node;
   }

   private static List<String> names(JsonNode node) {
      List<String> names = new ArrayList<>();
      node.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
