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

import inetsoft.web.security.auth.ResourceExistsException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82615: the shared save refuses an unknown or missing task name with a plain
 * {@code Exception} carrying the Schedule tab's message. On the wiz endpoints that becomes an
 * {@code IllegalArgumentException}, answered as a 400 with the message, and every typed exception
 * passes through unchanged for its own handler.
 */
@Tag("core")
class WizScheduleServiceRefusedTest {
   @Test
   void aPlainRefusalBecomesAnArgumentErrorWithItsMessage() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleService.refused(() -> {
            throw new Exception("The task \"x\" was not found.");
         }));
      assertEquals("The task \"x\" was not found.", e.getMessage());
   }

   @Test
   void typedExceptionsPassThroughUnchanged() {
      ResourceExistsException exists = new ResourceExistsException("exists");
      assertSame(exists, assertThrows(ResourceExistsException.class,
         () -> WizScheduleService.refused(() -> { throw exists; })));

      IOException io = new IOException("disk");
      assertSame(io, assertThrows(IOException.class,
         () -> WizScheduleService.refused(() -> { throw io; })));
   }

   @Test
   void aPlainExceptionWithoutAMessageIsNotTurnedIntoAClientError() {
      Exception bare = new Exception();
      assertSame(bare, assertThrows(Exception.class,
         () -> WizScheduleService.refused(() -> { throw bare; })));
   }
}
