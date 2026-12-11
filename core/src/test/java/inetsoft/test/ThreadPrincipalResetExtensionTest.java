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

import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83102: a class that left a thread principal behind broke the next class run by the same
 * fork. The nested classes run in a fixed order; the second must start with no thread principal
 * even though the first never cleared the one it set.
 */
@Tag("core")
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
class ThreadPrincipalResetExtensionTest {
   @Test
   void outerClassStartsWithoutThreadPrincipal() {
      assertNull(ThreadContext.getPrincipal());
   }

   @Nested
   @Order(1)
   class Leaker {
      @Test
      void leavesThreadPrincipalBehind() {
         Principal leaked = () -> "leaked";
         ThreadContext.setPrincipal(leaked);
         assertNotNull(ThreadContext.getPrincipal());
      }
   }

   @Nested
   @Order(2)
   class Victim {
      @Test
      void startsWithoutThreadPrincipal() {
         assertNull(ThreadContext.getPrincipal());
      }
   }
}
