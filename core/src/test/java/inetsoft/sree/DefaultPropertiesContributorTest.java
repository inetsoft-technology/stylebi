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
package inetsoft.sree;

import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.InputStream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The default properties of the {@link DefaultPropertiesContributor} services are added to the
 * ones in {@code defaults.properties} without replacing any, and the core module registers none.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DefaultPropertiesContributorTest {
   @Test
   void theContributedPropertiesAreAddedWithoutReplacingADefault() throws Exception {
      Properties prop = loadDefaultsResource();
      String weekStart = prop.getProperty("week.start");
      int size = prop.size();

      EarlyLoadedProperties.addContributedDefaults(prop, List.of(new TestContributor(
         "/inetsoft/sree/contributed-defaults-test.properties")));

      assertEquals("", prop.getProperty("contributed.defaults.test.empty"));
      assertEquals("contributed value", prop.getProperty("contributed.defaults.test.value"));
      assertNotNull(weekStart);
      assertEquals(weekStart, prop.getProperty("week.start"));
      assertEquals(size + 2, prop.size());
   }

   @Test
   void aMissingResourceIsSkipped() throws Exception {
      Properties prop = loadDefaultsResource();
      Properties expected = loadDefaultsResource();

      EarlyLoadedProperties.addContributedDefaults(prop, List.of(
         new TestContributor("/inetsoft/sree/no-such-defaults.properties"),
         new TestContributor((String[]) null)));

      assertEquals(expected, prop);
   }

   @Test
   void withoutContributorsTheDefaultsAreTheResource() throws Exception {
      Properties expected = loadDefaultsResource();
      Properties prop = loadDefaultsResource();

      EarlyLoadedProperties.addContributedDefaults(prop);

      assertEquals(expected, prop);
      assertEquals(expected, SreeEnv.getDefaultProperties());
   }

   private static Properties loadDefaultsResource() throws Exception {
      Properties prop = new Properties();

      try(InputStream in = DefaultPropertiesContributorTest.class.getResourceAsStream(
         "/inetsoft/report/defaults.properties"))
      {
         prop.load(in);
      }

      return prop;
   }

   private static final class TestContributor implements DefaultPropertiesContributor {
      TestContributor(String... names) {
         this.names = names == null ? null : List.of(names);
      }

      @Override
      public List<String> getResourceNames() {
         return names;
      }

      private final List<String> names;
   }
}
