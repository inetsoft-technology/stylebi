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
package inetsoft.sree.internal.cluster.ignite;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.sree.internal.cluster.ClusterTls;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Collects what {@link ClusterTls} logs while it is open.
 */
final class ClusterTlsLog implements AutoCloseable {
   ClusterTlsLog() {
      logger = (Logger) LoggerFactory.getLogger(ClusterTls.class);
      oldLevel = logger.getLevel();
      logger.setLevel(Level.DEBUG);
      appender.start();
      logger.addAppender(appender);
   }

   List<String> warnings() {
      return messages(Level.WARN);
   }

   List<String> messages(Level level) {
      return appender.list.stream()
         .filter(event -> event.getLevel() == level)
         .map(ILoggingEvent::getFormattedMessage)
         .toList();
   }

   @Override
   public void close() {
      logger.detachAppender(appender);
      logger.setLevel(oldLevel);
   }

   private final Logger logger;
   private final Level oldLevel;
   private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
}
