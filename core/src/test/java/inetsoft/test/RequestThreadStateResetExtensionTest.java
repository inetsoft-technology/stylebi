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

import inetsoft.report.composition.WorksheetService;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.CoreTool;
import org.junit.jupiter.api.*;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83482: a class that left user messages or asset exceptions on the fork thread made a later
 * class in the same fork report them as its own errors (InputValueServiceWriteBackTest's "Slider1"
 * failures surfacing in ChartWriteGuardRealStackTest). The nested classes run in a fixed order;
 * the second must start with clean request thread state even though the first never cleared what
 * it left behind.
 */
@Tag("core")
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
class RequestThreadStateResetExtensionTest {
   @Test
   void outerClassStartsWithCleanRequestThreadState() {
      assertCleanRequestThreadState();
   }

   @Nested
   @Order(1)
   class Leaker {
      @Test
      void leavesRequestThreadStateBehind() {
         List<Exception> exceptions = new ArrayList<>();
         exceptions.add(new RuntimeException("The column of assembly \"Slider1\" is invalid: null."));
         WorksheetService.ASSET_EXCEPTIONS.set(exceptions);
         AssetRepository.ASSET_ERRORS.set("leaked");
         CoreTool.setUserMessageAssemblyName("Slider1");
         CoreTool.addUserMessage("The row of input assembly \"Slider1\" is invalid:-1");

         assertNotNull(WorksheetService.ASSET_EXCEPTIONS.get());
         assertNotNull(AssetRepository.ASSET_ERRORS.get());
         assertFalse(CoreTool.peekUserMessages().isEmpty());
      }
   }

   @Nested
   @Order(2)
   class Victim {
      @Test
      void startsWithCleanRequestThreadState() {
         assertCleanRequestThreadState();
      }
   }

   private static void assertCleanRequestThreadState() {
      assertNull(WorksheetService.ASSET_EXCEPTIONS.get(), "stale asset exceptions");
      assertNull(AssetRepository.ASSET_ERRORS.get(), "stale asset errors");
      assertTrue(CoreTool.peekUserMessages().isEmpty(), "stale user messages");

      // a message added now must not be tagged with an assembly another class left set
      CoreTool.addUserMessage("probe");
      String assemblyName = CoreTool.peekUserMessages().get(0).getAssemblyName();
      CoreTool.clearUserMessage();
      assertTrue(assemblyName == null || assemblyName.isEmpty(), "stale message assembly name");
   }
}
