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
package inetsoft.uql.rest;

import inetsoft.uql.XTableNode;
import inetsoft.util.CoreTool;
import inetsoft.util.UserMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #86230: the REST runtime rethrows the runner's user message without a cause, so the message
 * itself has to say that the host is unknown.
 */
class AbstractQueryRunnerUnknownHostTest {
   @BeforeEach
   @AfterEach
   void clearMessages() {
      CoreTool.clearUserMessage();
   }

   @Test
   void unknownHostIsNamed() {
      assertMessage("Error executing Rest query: Unknown host: api-host",
                    new IOException("request failed", new UnknownHostException("api-host")));
   }

   @Test
   void otherFailuresKeepTheirOwnMessage() {
      assertMessage("Error executing Rest query: request failed",
                    new IOException("request failed", new IOException("reset")));
   }

   private static void assertMessage(String expected, Exception failure) {
      new Runner().logException(failure);
      UserMessage message = CoreTool.getUserMessage();
      assertEquals(expected, message.getMessage());
   }

   private static final class Runner extends AbstractQueryRunner<AbstractRestQuery> {
      private Runner() {
         super(null);
      }

      @Override
      public XTableNode run() {
         return null;
      }

      @Override
      public XTableNode runStream() {
         return null;
      }
   }
}
