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
package inetsoft.web.wiz.service;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83195: geo apply must resolve the targets geo_detect advertises (composite labels), and
 * must reject targets that are not features of the map type instead of storing them silently.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizGeoTargetResolverTest {
   private static final int STATE = 2;
   private static final int CITY = 1001;
   private static final int ZIP = 1002;

   @Test
   void compositeLabelResolvesToTheFeatureId() {
      WizGeoTargetResolver r = new WizGeoTargetResolver("U.S.", STATE);
      WizGeoTargetResolver.Result res = r.resolve("California, United States");

      assertTrue(res.accepted(), res.reason());
      assertEquals(r.resolve("California").id(), res.id());
   }

   @Test
   void shortNameAndIdResolve() {
      WizGeoTargetResolver r = new WizGeoTargetResolver("U.S.", STATE);
      String id = r.resolve("California").id();

      assertNotNull(id);
      assertEquals(id, r.resolve(id).id());
      assertEquals(id, r.resolve("US-CA").id());
   }

   @Test
   void nonexistentTargetIsRejected() {
      WizGeoTargetResolver.Result res =
         new WizGeoTargetResolver("U.S.", STATE).resolve("Nowhere Land");

      assertFalse(res.accepted());
      assertTrue(res.reason().contains("Nowhere Land"));
   }

   @Test
   void idOfAnotherMapTypeIsRejected() {
      WizGeoTargetResolver us = new WizGeoTargetResolver("U.S.", STATE);
      String ontario = new WizGeoTargetResolver("Canada", STATE).resolve("Ontario").id();

      assertNotNull(ontario);
      assertFalse(us.resolve(ontario).accepted());
      assertFalse(us.resolve("Ontario, Canada").accepted());
      assertFalse(us.resolve("Ontario").accepted());
   }

   @Test
   void zipLayerChecksThePointSet() {
      WizGeoTargetResolver r = new WizGeoTargetResolver("U.S.", ZIP);

      assertTrue(r.resolve("10004").accepted());
      assertFalse(r.resolve("not-a-zip").accepted());
   }

   @Test
   void duplicateCityLabelIsRejectedAsAmbiguousListingCandidates() {
      WizGeoTargetResolver.Result res =
         new WizGeoTargetResolver("World", CITY).resolve("Yiyang, Hunan, China");

      assertFalse(res.accepted());
      assertTrue(res.reason().contains("ambiguous"), res.reason());
      assertTrue(res.reason().contains("CHN0167") && res.reason().contains("CHN0379"),
                 res.reason());
   }

   @Test
   void uniqueCityLabelResolves() {
      assertTrue(new WizGeoTargetResolver("World", CITY).resolve("Toronto, Canada").accepted() ||
                 new WizGeoTargetResolver("World", CITY).resolve("Ottawa, Ontario, Canada")
                    .accepted());
   }
}
