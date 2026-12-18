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
package inetsoft.web.viewsheet.service;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@Tag("core")
class ComposerClientServiceTest {
   private ComposerClientService service;

   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() {
      Cluster cluster = mock(Cluster.class);
      when(cluster.getReplicatedMap(anyString())).thenAnswer(
         i -> mock(DistributedMap.class, AdditionalAnswers.delegatesTo(new HashMap<>())));
      service = new ComposerClientService(cluster);
      service.init();
   }

   @Test
   void newestWindowWinsUntilAnotherIsFocused() throws Exception {
      service.setSessionID("http1", "a");
      Thread.sleep(5);
      service.setSessionID("http1", "b");
      assertEquals("b", service.getFirstSimpSessionId("http1"));

      Thread.sleep(5);
      service.setFocused("a");
      assertEquals("a", service.getFirstSimpSessionId("http1"));
   }

   @Test
   void onlyWindowsOfTheSameHttpSessionAreConsidered() throws Exception {
      service.setSessionID("http1", "a");
      Thread.sleep(5);
      service.setSessionID("http2", "b");

      assertEquals("a", service.getFirstSimpSessionId("http1"));
      assertEquals("b", service.getFirstSimpSessionId("http2"));
      assertNull(service.getFirstSimpSessionId("http3"));
   }

   @Test
   void focusOfAnUnknownWindowIsIgnoredAndRemovalFallsBack() throws Exception {
      service.setSessionID("http1", "a");
      Thread.sleep(5);
      service.setSessionID("http1", "b");
      service.setFocused("gone");
      assertEquals("b", service.getFirstSimpSessionId("http1"));

      StompHeaderAccessor headers = StompHeaderAccessor.create(StompCommand.DISCONNECT);
      headers.setSessionId("b");
      service.removeFromSessionList(headers);
      assertEquals("a", service.getFirstSimpSessionId("http1"));
   }
}
