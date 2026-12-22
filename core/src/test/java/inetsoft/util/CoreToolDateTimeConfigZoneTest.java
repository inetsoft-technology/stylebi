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
package inetsoft.util;

import inetsoft.test.*;
import inetsoft.util.pojava.datetime.DateTime;
import inetsoft.util.pojava.datetime.DateTimeConfig;
import inetsoft.util.pojava.datetime.IDateTimeConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.*;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84056: the cached date time config of CoreTool.getDateTimeConfig() captures the default
 * time zone when it is built, so a zone-less value parsed after the default zone changed was
 * still read in the first zone. The result then depended on which test (or code) built the
 * config first.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CoreToolDateTimeConfigZoneTest {
   @BeforeEach
   void saveZone() {
      zone = TimeZone.getDefault();
      // the pojava global default is a lazily built singleton that captures the default zone;
      // build it now, before this test changes the zone, so it does not stay in UTC for the
      // classes that run later in the same JVM
      globalDefault = DateTimeConfig.getGlobalDefault();
   }

   @AfterEach
   void restoreZone() {
      TimeZone.setDefault(zone);
      DateTimeConfig.setGlobalDefault(globalDefault);
   }

   @Test
   void zonelessValueIsParsedInTheCurrentDefaultZone() {
      for(String id : new String[] { "UTC", "Europe/Berlin", "America/New_York", "Europe/Berlin" }) {
         TimeZone.setDefault(TimeZone.getTimeZone(id));
         long millis = DateTime.parse("2026-03-10T08:00:00", CoreTool.getDateTimeConfig())
            .toMillis();
         LocalDateTime local = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis),
                                                       ZoneId.of(id));
         assertEquals(LocalDateTime.of(2026, 3, 10, 8, 0), local, id);
      }
   }

   private TimeZone zone;
   private IDateTimeConfig globalDefault;
}
