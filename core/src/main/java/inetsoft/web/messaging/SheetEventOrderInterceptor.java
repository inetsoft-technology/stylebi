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
package inetsoft.web.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.*;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.*;

/**
 * Channel interceptor that hands the events one HTTP session sends for one runtime sheet to the
 * client inbound channel's thread pool one at a time, in the order they were received. The next
 * event of the sheet is released only after every subscriber has finished handling the previous
 * one. The exception is the chart areas events: a dashboard asks for the areas of every chart at
 * once, so up to {@value #MAX_PARALLEL_READS} of them for different charts that are next to each
 * other in the receive order are handled at the same time (Bug #85335). Only the events of charts
 * that can be built in any order take part, see
 * {@code VSChartModel.VSChartModelFactory.isParallelLoad()}. No other event of the sheet overlaps
 * them or overtakes a held event. Events for other sheets, frames without a sheet runtime
 * id (subscriptions, heartbeats), the cancel events and the flyover events are not held, so a
 * cancel can still reach the query
 * it is meant to stop and a newer flyover can still cancel an older one (Bug #77155).
 * <p>
 * Without this, the events run concurrently on the pool and a later event (e.g. a selection delta
 * or a range slider range) can be applied before an earlier one (Bug #77887). Spring's
 * {@code setPreserveReceiveOrder} would order the whole session, which is shared by every sheet
 * of a browser window and would also queue the cancel events. The events are ordered by HTTP
 * session rather than STOMP session, so the events a client sends after it reconnects are still
 * applied after the ones it sent before. The held events of a disconnected STOMP session are not
 * dropped, the client reconnects and keeps using its sheets.
 * <p>
 * A touch-asset event that only keeps the sheet alive (no auto save or refresh) is not held
 * either, or the sheet is recycled as expired while a long event runs on it.
 * <p>
 * The periodic touch-asset event is not queued again while the same event is held for the sheet
 * with only touch-asset events after it, so a refresh that takes longer than the refresh interval
 * cannot build a backlog, and a touch-asset (e.g. an auto save) is never moved before a later
 * event. A close is not held behind the running event unless events other than touch-assets and
 * the reloads of table data (table data count, table reload, table mode, which the Composer queues
 * behind a table that is still loading) are held, so closing a busy sheet still cancels its query
 * without overtaking a held event (e.g. a save) sent before the close. The held touch-assets and
 * table reloads are dropped when the close is sent. A close that is not held can run while up to
 * {@value #MAX_PARALLEL_READS} chart areas events are still running.
 * <p>
 * The tickets are kept out of the message headers, which are copied into the
 * {@code ServiceProxyContext} of cluster calls. Only the ticket id is put in a header.
 * <p>
 * This must be the first interceptor of the channel, so a held event has not been through the
 * other interceptors yet when it is released.
 */
public class SheetEventOrderInterceptor implements ExecutorChannelInterceptor {
   public SheetEventOrderInterceptor(ObjectMapper objectMapper) {
      this.objectMapper = objectMapper;
   }

   @Override
   public Message<?> preSend(Message<?> message, MessageChannel channel) {
      MessageHeaders headers = message.getHeaders();

      if(headers.get(TICKET_HEADER) instanceof Long id) {
         // released by sendNext(), count the subscribers it is now dispatched to
         Ticket ticket = tickets.get(id);

         if(ticket != null) {
            ticket.subscriberCount = getSubscriberCount(channel);
         }

         return message;
      }

      Key key = getOrderKey(message);
      SimpMessageHeaderAccessor accessor =
         MessageHeaderAccessor.getAccessor(message, SimpMessageHeaderAccessor.class);
      int subscriberCount = getSubscriberCount(channel);

      if(key == null || accessor == null || !accessor.isMutable() || subscriberCount == 0) {
         return message;
      }

      String destination = SimpMessageHeaderAccessor.getDestination(headers);

      if(isKeepAlive(destination, message)) {
         return message;
      }

      Ticket ticket = new Ticket(nextId.incrementAndGet(), key, message,
                                 getParallelChart(destination, message));
      ticket.subscriberCount = subscriberCount;
      // set before the ticket is queued, sendNext() may send the message as soon as it is
      accessor.setHeader(TICKET_HEADER, ticket.id);
      AtomicReference<Action> action = new AtomicReference<>(Action.HOLD);

      queues.compute(key, (k, queue) -> {
         if(queue == null) {
            queue = new SheetQueue();
         }
         else if(CLOSE_DESTINATIONS.contains(destination) && onlyDiscardableHeld(queue.held)) {
            // only running events are queued, or only events that are of no use once the sheet
            // is closed (periodic events like an auto save, and the reloads of table data that
            // the Composer sends while a table loads) are held after it, let the close cancel
            // the running event. The held ones are dropped, they must not run after the close
            // (Bug #81374)
            queue.held.forEach(held -> tickets.remove(held.id));
            queue.held.clear();
            action.set(Action.SEND_UNORDERED);
            return queue;
         }
         else if(COALESCED_DESTINATIONS.contains(destination) && isHeld(queue.held, message)) {
            action.set(Action.DROP);
            return queue;
         }

         if(queue.held.isEmpty() && canRun(queue.running, ticket)) {
            queue.running.add(ticket);
            action.set(Action.SEND);
         }
         else {
            queue.held.add(ticket);
         }

         tickets.put(ticket.id, ticket);
         return queue;
      });

      switch(action.get()) {
      case SEND:
         return message;
      case SEND_UNORDERED:
         accessor.removeHeader(TICKET_HEADER);
         return message;
      default:
         // returning null holds the event (it is sent when the ones before it are handled) or
         // drops a duplicate of a held event
         return null;
      }
   }

   @Override
   public void afterSendCompletion(Message<?> message, MessageChannel channel, boolean sent,
                                   Exception ex)
   {
      // the event will never be handled (rejected by another interceptor or failed to send)
      if(!sent && getTicket(message) instanceof Ticket ticket) {
         sendNext(ticket, channel);
      }
   }

   @Override
   public void afterMessageHandled(Message<?> message, MessageChannel channel,
                                   MessageHandler handler, Exception ex)
   {
      if(getTicket(message) instanceof Ticket ticket &&
         ticket.handled.incrementAndGet() == ticket.subscriberCount)
      {
         sendNext(ticket, channel);
      }
   }

   private void sendNext(Ticket done, MessageChannel channel) {
      List<Ticket> next = new ArrayList<>();

      queues.computeIfPresent(done.key, (k, queue) -> {
         if(queue.running.remove(done)) {
            tickets.remove(done.id);

            while(!queue.held.isEmpty() && canRun(queue.running, queue.held.peek())) {
               Ticket ticket = queue.held.poll();
               queue.running.add(ticket);
               next.add(ticket);
            }
         }

         // nothing is held when nothing runs, canRun() accepts any event then
         return queue.running.isEmpty() ? null : queue;
      });

      for(Ticket ticket : next) {
         try {
            channel.send(ticket.message);
         }
         catch(Exception e) {
            // afterSendCompletion() has released the event after it
            LOG.error("Failed to send held event {}", ticket.message, e);
         }
      }
   }

   /**
    * Check if the event can be handled while the running ones are. Only the areas events of
    * different charts run together, at most {@value #MAX_PARALLEL_READS} of them, as each holds a
    * thread of the inbound pool that all users share for as long as its query runs. Building a
    * graph writes runtime state of the chart and the shared color frames of the sheet, so only
    * the charts that the server marked as independent of the order take part.
    */
   private static boolean canRun(Set<Ticket> running, Ticket ticket) {
      if(running.isEmpty()) {
         return true;
      }

      if(running.size() >= MAX_PARALLEL_READS || ticket.parallelChart == null) {
         return false;
      }

      for(Ticket other : running) {
         // an event for the same chart is handled after the one before it
         if(other.parallelChart == null || other.parallelChart.equals(ticket.parallelChart)) {
            return false;
         }
      }

      return true;
   }

   /**
    * Get the chart of a chart areas event that may run together with the areas events of other
    * charts. The payload also holds the size of the chart, so two events of one chart can differ
    * and only the chart name identifies it. A payload that cannot be parsed is treated as ordered.
    *
    * @return the chart name, or <tt>null</tt> if the event must run alone.
    */
   private String getParallelChart(String destination, Message<?> message) {
      if(!CHART_AREAS_DESTINATION.equals(destination)) {
         return null;
      }

      JsonNode event = readEvent(message);

      if(event == null || !event.path("parallelLoad").asBoolean(false)) {
         return null;
      }

      return event.path("chartName").asText(null);
   }

   private JsonNode readEvent(Message<?> message) {
      if(!(message.getPayload() instanceof byte[] payload)) {
         return null;
      }

      try {
         JsonNode event = objectMapper.readTree(payload);
         return event != null && event.isObject() ? event : null;
      }
      catch(IOException e) {
         return null;
      }
   }

   /**
    * Check if the event is a touch-asset that neither auto saves (changed) nor refreshes (update)
    * the sheet. It only refreshes the heartbeat of the sheet, which does not depend on the order.
    * A payload that cannot be parsed is treated as ordered.
    */
   private boolean isKeepAlive(String destination, Message<?> message) {
      if(!TOUCH_ASSET_DESTINATION.equals(destination)) {
         return false;
      }

      JsonNode event = readEvent(message);
      return event != null && !event.path("changed").asBoolean(false) &&
         !event.path("update").asBoolean(false);
   }

   private Ticket getTicket(Message<?> message) {
      return message.getHeaders().get(TICKET_HEADER) instanceof Long id ? tickets.get(id) : null;
   }

   /**
    * Check if an event with the same destination and payload is held (not running) and only
    * coalesced events are held after it, so dropping the new event moves nothing before an event
    * that changes the sheet.
    */
   private static boolean isHeld(Deque<Ticket> heldTickets, Message<?> message) {
      String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
      Iterator<Ticket> iterator = heldTickets.descendingIterator();

      while(iterator.hasNext()) {
         Message<?> held = iterator.next().message;
         String heldDestination = SimpMessageHeaderAccessor.getDestination(held.getHeaders());

         if(Objects.equals(destination, heldDestination) &&
            Objects.deepEquals(message.getPayload(), held.getPayload()))
         {
            return true;
         }

         if(!COALESCED_DESTINATIONS.contains(heldDestination)) {
            return false;
         }
      }

      return false;
   }

   /**
    * Check if every held event can be dropped when the sheet is closed, see
    * {@link #isDiscardableOnClose(String)}.
    */
   private static boolean onlyDiscardableHeld(Deque<Ticket> held) {
      for(Ticket ticket : held) {
         String heldDestination =
            SimpMessageHeaderAccessor.getDestination(ticket.message.getHeaders());

         if(!isDiscardableOnClose(heldDestination)) {
            return false;
         }
      }

      return true;
   }

   /**
    * Check if a held event can be dropped when the sheet is closed. These events do not change
    * what a save writes: the periodic events, and the reloads of table data (and the table mode
    * that selects what is loaded). Dropping them is also what stops a close from being held
    * behind a table that never finishes loading, as the Composer queues a table data count and a
    * reload of the table behind the running one (Bug #81374). Any other held event (e.g. a save)
    * is not dropped, and the close stays behind it.
    */
   private static boolean isDiscardableOnClose(String destination) {
      if(destination == null) {
         return false;
      }

      if(COALESCED_DESTINATIONS.contains(destination) ||
         DISCARDABLE_ON_CLOSE_DESTINATIONS.contains(destination))
      {
         return true;
      }

      for(String prefix : DISCARDABLE_ON_CLOSE_PREFIXES) {
         if(destination.startsWith(prefix)) {
            return true;
         }
      }

      return false;
   }

   private static int getSubscriberCount(MessageChannel channel) {
      return channel instanceof ExecutorSubscribableChannel execChannel ?
         execChannel.getSubscribers().size() : 0;
   }

   private static Key getOrderKey(Message<?> message) {
      MessageHeaders headers = message.getHeaders();

      if(SimpMessageHeaderAccessor.getMessageType(headers) != SimpMessageType.MESSAGE) {
         return null;
      }

      String sessionId = getSessionId(headers);
      String destination = SimpMessageHeaderAccessor.getDestination(headers);
      String runtimeId = SimpMessageHeaderAccessor.getFirstNativeHeader("sheetRuntimeId", headers);

      if(sessionId == null || runtimeId == null || UNORDERED_DESTINATIONS.contains(destination)) {
         return null;
      }

      return new Key(sessionId, runtimeId);
   }

   /**
    * Get the HTTP session of the event, which a reconnected STOMP session keeps, or the STOMP
    * session if there is none.
    */
   private static String getSessionId(MessageHeaders headers) {
      Map<String, Object> attributes = SimpMessageHeaderAccessor.getSessionAttributes(headers);
      Object httpSessionId = attributes == null ? null :
         attributes.get(HttpSessionHandshakeInterceptor.HTTP_SESSION_ID_ATTR_NAME);

      return httpSessionId != null ?
         "http:" + httpSessionId : SimpMessageHeaderAccessor.getSessionId(headers);
   }

   // for testing
   int getPendingSheetCount() {
      return queues.size();
   }

   // for testing
   int getQueuedEventCount() {
      return tickets.size();
   }

   private record Key(String sessionId, String runtimeId) {
   }

   private enum Action { SEND, SEND_UNORDERED, HOLD, DROP }

   // the events of one sheet, only accessed in the compute functions of queues
   private static final class SheetQueue {
      // the events that were sent and are not handled yet
      private final Set<Ticket> running = new HashSet<>();
      // the events that wait, in receive order
      private final Deque<Ticket> held = new ArrayDeque<>();
   }

   private static final class Ticket {
      Ticket(long id, Key key, Message<?> message, String parallelChart) {
         this.id = id;
         this.key = key;
         this.message = message;
         this.parallelChart = parallelChart;
      }

      @Override
      public String toString() {
         return "Ticket[" + key + "]";
      }

      private final long id;
      private final Key key;
      private final Message<?> message;
      // the chart of an areas event that may run with others, see getParallelChart()
      private final String parallelChart;
      // the subscribers the event was dispatched to, set when it is sent
      private volatile int subscriberCount;
      private final AtomicInteger handled = new AtomicInteger(0);
   }

   private final ObjectMapper objectMapper;
   private final Map<Key, SheetQueue> queues = new ConcurrentHashMap<>();
   private final Map<Long, Ticket> tickets = new ConcurrentHashMap<>();
   private final AtomicLong nextId = new AtomicLong();

   private static final String TICKET_HEADER = SheetEventOrderInterceptor.class.getName() + ".ticket";
   // events that cancel the running query of the sheet, they must not wait for it, and the
   // flyover events, a newer flyover cancels the query of an older one (Bug #77155). Each
   // endpoint has a comment pointing here, add one to a new endpoint of this kind.
   private static final Set<String> UNORDERED_DESTINATIONS = Set.of(
      "/events/composer/viewsheet/cancelViewsheet",
      "/events/vschart/cancel-query",
      "/events/composer/worksheet/cancel-loading",
      "/events/composer/worksheet/query/stop",
      "/events/composer/ws/join/cancel-ws-join/",
      "/events/vs/wizard/use-meta",
      "/events/vschart/flyover",
      "/events/table/flyover");
   // events that close the sheet and cancel its running query
   private static final Set<String> CLOSE_DESTINATIONS = Set.of(
      "/events/composer/viewsheet/close",
      "/events/ws/close",
      "/events/close");
   private static final String CHART_AREAS_DESTINATION = "/events/vschart/areas";
   private static final int MAX_PARALLEL_READS = 4;
   private static final String TOUCH_ASSET_DESTINATION = "/events/composer/touch-asset";
   // periodic events, a copy of one that is already held is dropped
   private static final Set<String> COALESCED_DESTINATIONS = Set.of(TOUCH_ASSET_DESTINATION);
   // events that only (re)load the data of a table, see isDiscardableOnClose()
   private static final Set<String> DISCARDABLE_ON_CLOSE_DESTINATIONS = Set.of(
      "/events/composer/worksheet/table-data-count");
   private static final List<String> DISCARDABLE_ON_CLOSE_PREFIXES = List.of(
      "/events/ws/table/reload-table-data/",
      "/events/table/reload-table-data",
      "/events/composer/worksheet/table-mode/",
      "/events/composer/worksheet/dependings-table-mode/");
   private static final Logger LOG = LoggerFactory.getLogger(SheetEventOrderInterceptor.class);
}
