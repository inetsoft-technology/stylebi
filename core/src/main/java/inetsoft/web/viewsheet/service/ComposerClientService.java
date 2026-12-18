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
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.Map;

@Service
public class ComposerClientService {
   @Autowired
   public ComposerClientService(Cluster cluster) {
      this.cluster = cluster;
   }

   @PostConstruct
   public void init() {
      composerClients = cluster.getReplicatedMap(getClass().getName() + ".sessions");
      focusTimes = cluster.getReplicatedMap(getClass().getName() + ".focus");
   }

   public void removeFromSessionList(StompHeaderAccessor headers) {
      String simpSessionId = headers.getSessionId();

      if(simpSessionId != null) {
         composerClients.remove(simpSessionId);
         focusTimes.remove(simpSessionId);
      }
   }

   /**
    * Gets the composer window of the HTTP session that commands should go to: the one that
    * was focused last. A window that has just connected counts as focused, so with a single
    * window, or none focused since, this is the newest one.
    */
   public String getFirstSimpSessionId(String httpSessionId) {
      return composerClients.entrySet().stream()
         .filter(e -> httpSessionId.equals(e.getValue()))
         .map(Map.Entry::getKey)
         .max(Comparator.comparingLong(this::getFocusTime))
         .orElse(null);
   }

   /**
    * Removes every composer registration of an HTTP session. Used when the browser reports that
    * no composer tab answers, i.e. the registrations are stale (lost disconnect event).
    */
   public void removeAll(String httpSessionId) {
      composerClients.entrySet().stream()
         .filter(e -> httpSessionId.equals(e.getValue()))
         .map(Map.Entry::getKey)
         .toList()
         .forEach(composerClients::remove);
   }

   public void setSessionID(String httpSessionId, String simpSessionId) {
      composerClients.put(simpSessionId, httpSessionId);
      setFocused(simpSessionId);
   }

   /**
    * Records that the composer window was just focused by the user.
    */
   public void setFocused(String simpSessionId) {
      if(simpSessionId != null && composerClients.containsKey(simpSessionId)) {
         focusTimes.put(simpSessionId, System.currentTimeMillis());
      }
   }

   private long getFocusTime(String simpSessionId) {
      Long time = focusTimes.get(simpSessionId);
      return time == null ? 0L : time;
   }

   public static final String COMMANDS_TOPIC = "/composer-client";
   // key = simpSessionId, value = httpSessionId (cluster-wide replicated map)
   private DistributedMap<String, String> composerClients;
   // key = simpSessionId, value = time the window was last focused
   private DistributedMap<String, Long> focusTimes;
   private final Cluster cluster;
}
