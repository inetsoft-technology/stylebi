/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.session;

import inetsoft.sree.RepletRepository;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.*;
import inetsoft.util.audit.SessionRecord;
import inetsoft.web.admin.server.NodeProtectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.session.*;
import org.springframework.util.Assert;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import javax.cache.Cache;
import javax.cache.CacheException;
import java.io.Serializable;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class IgniteSessionRepository
   implements FindByIndexNameSessionRepository<IgniteSessionRepository.IgniteSession>,
   MapChangeListener<String, MapSession>, InitializingBean, DisposableBean
{
   public IgniteSessionRepository(SecurityEngine securityEngine,
                                  AuthenticationService authenticationService,
                                  NodeProtectionService nodeProtectionService,
                                  Cluster cluster)
   {
      this.securityEngine = securityEngine;
      this.authenticationService = authenticationService;
      this.nodeProtectionService = nodeProtectionService;
      this.cluster = cluster;
   }

   @Override
   public void afterPropertiesSet() {
      this.sessions = cluster.getCache(
         this.sessionMapName, true, new PropertyAccessedExpiryPolicy());
      this.cluster.addReplicatedMapListener(this.sessionMapName, this);
      // start the shared attribute cache now, the only partition map exchange it causes
      getSessionAttributes();
   }

   @Override
   public void destroy() throws Exception {
      this.cluster.removeReplicatedMapListener(this.sessionMapName, this);
   }

   public void setSessionMapName(String sessionMapName) {
      Assert.hasText(sessionMapName, "Map name must not be empty");
      this.sessionMapName = sessionMapName;
   }

   public void setFlushMode(FlushMode flushMode) {
      Objects.requireNonNull(flushMode, "FlushMode cannot be null");
      this.flushMode = flushMode;
   }

   public void setSaveMode(SaveMode saveMode) {
      Objects.requireNonNull(saveMode, "SaveMode cannot be null");
      this.saveMode = saveMode;
   }

   public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
      Objects.requireNonNull(sessionIdGenerator, "SessionIdGenerator cannot be null");
      this.sessionIdGenerator = sessionIdGenerator;
   }

   @Override
   public IgniteSession createSession() {
      MapSession cached = new MapSession(this.sessionIdGenerator);
      javax.cache.expiry.Duration expiry = PropertyAccessedExpiryPolicy.getExpiryFromProperty();
      cached.setMaxInactiveInterval(
         Duration.ofSeconds(expiry.getTimeUnit().toSeconds(expiry.getDurationAmount())));
      createSessionAttributes(cached.getId());
      IgniteSession session = new IgniteSession(cached, true);
      session.flushImmediateIfNecessary();
      return session;
   }

   @Override
   public void save(IgniteSession session) {
      if(session.isNew) {
         withRetry(() -> this.sessions.put(session.getId(), session.getDelegate()));
      }
      else if(session.sessionIdChanged) {
         String oldId = session.originalId;
         // Note: remove + put are not wrapped in a distributed transaction, so there is a brief
         // window where neither the old nor the new key exists. On retry, remove is a no-op if
         // already gone and put sets the new key, making this safe to retry. (Bug #74131)
         withRetry(() -> {
            this.sessions.remove(oldId);
            this.sessions.put(session.getId(), session.getDelegate());
         });
         session.originalId = session.getId();
      }
      else if(session.hasChanges()) {
         Instant lastAccessedTime =
            session.lastAccessedTimeChanged ? session.getLastAccessedTime() : null;
         Duration maxInactiveInterval =
            session.maxInactiveIntervalChanged ? session.getMaxInactiveInterval() : null;

         withRetry(() -> this.sessions.invoke(
            session.getId(), new SessionUpdateEntryProcessor(),
            lastAccessedTime, maxInactiveInterval));
      }

      session.clearChangeFlags();
   }

   /**
    * Execute a session cache operation with retry on topology-change exceptions.
    *
    * <p>When an Ignite primary node leaves the cluster mid-transaction the commit is
    * rolled back with {@code IgniteTxRollbackCheckedException} (caused by
    * {@code ClusterTopologyCheckedException}).  After the topology stabilises Ignite
    * reassigns the partition, so retrying the same operation will succeed.  Session
    * saves and deletes are idempotent on retry, so retrying is safe.
    *
    * <p>3 retries × 200 ms = up to 600 ms overhead, which gives Ignite sufficient time
    * to stabilise the topology for session operations while keeping user-visible latency
    * low. (IgniteDistributedMap uses 5 retries for internal data operations where
    * higher retry counts are acceptable.)
    */
   private void withRetry(Runnable operation) {
      int attempts = 0;

      while(true) {
         try {
            operation.run();
            return;
         }
         catch(RuntimeException e) {
            if(!isTopologyException(e) || ++attempts > SAVE_MAX_RETRIES) {
               throw e;
            }

            LOG.warn("Session operation failed due to cluster topology change, retrying ({}/{})",
                     attempts, SAVE_MAX_RETRIES, e);

            try {
               Thread.sleep(SAVE_RETRY_DELAY_MS);
            }
            catch(InterruptedException ie) {
               Thread.currentThread().interrupt();
               throw new RuntimeException("Interrupted while retrying session operation", ie);
            }
         }
      }
   }

   /**
    * Returns {@code true} if the exception (or any cause in its chain) indicates that an
    * Ignite cluster topology change caused the operation to fail — i.e. the primary node
    * for the affected partition left the grid mid-transaction.
    *
    * <p>Class names are matched by string rather than {@code instanceof} to avoid a
    * hard compile-time dependency on Ignite internal classes
    * ({@code org.apache.ignite.internal.*}) that are not part of the public API and
    * may be relocated or renamed across major Ignite versions.
    */
   private static boolean isTopologyException(Throwable e) {
      for(Throwable t = e; t != null; t = t.getCause()) {
         String name = t.getClass().getName();

         if(name.contains("ClusterTopologyCheckedException") ||
            name.contains("ClusterTopologyException") ||
            name.contains("IgniteTxRollbackCheckedException"))
         {
            return true;
         }
      }

      return false;
   }

   @Override
   public IgniteSession findById(String id) {
      MapSession saved = this.sessions.get(id);

      if(saved == null) {
         return null;
      }

      if(saved.isExpired()) {
         deleteById(saved.getId());
         return null;
      }

      return new IgniteSession(saved, false);
   }

   /**
    * Resolves a session read by a background scan of {@link #sessions} (an {@code iterator()}
    * entry) without renewing its Ignite access TTL, unlike {@link #findById}. Any {@code get}
    * through {@link #sessions} resets the TTL (see {@link PropertyAccessedExpiryPolicy}); iteration
    * does not. Only the request path ({@link #findById} for the requesting session) should keep a
    * session alive. A background reader that renewed every live session kept the TTL from firing
    * when an idle session timed out, so the session ended late (Bug #77886).
    *
    * <p>An expired session is still swept here. It is re-read through {@link #findById}, which
    * deletes it if it is still expired (so a session renewed by a concurrent request since the
    * iteration is not deleted). Returns {@code null} only on that expired path, when the session
    * is deleted or already gone. A live session is always returned as a wrapper of the iterated
    * value, even if another thread deletes it concurrently.
    */
   private IgniteSession findIteratedSession(MapSession session) {
      if(session.isExpired()) {
         return findById(session.getId());
      }

      return new IgniteSession(session, false);
   }

   @Override
   public void deleteById(String id) {
      MapSession session = this.sessions.get(id);

      if(session == null) {
         // A session invalidated before its first save() was never in the sessions cache, so no
         // remove event will purge its attributes (Bug #78108)
         purgeSessionAttributesLater(id);
         return;
      }

      IgniteSession igniteSession = new IgniteSession(session, false);
      withRetry(() -> this.sessions.remove(id));
      sendApplicationEvent(new SessionExpiredEvent(this.getClass().getName(), igniteSession));

      // deregister the principal explicitly, using the properly-wrapped IgniteSession we already
      // hold, rather than relying on entryRemoved()/entryExpired()'s own reaction to this same
      // removal (bug #76953, fix round 2). That reaction is dispatched asynchronously, on a
      // dedicated single-thread executor separate from this call's thread, so it is not
      // guaranteed to run after (or become a no-op because of) this call -- it is only that in
      // the overwhelming majority of executions, since the async dispatch takes many more hops
      // than this method's own next few synchronous lines. The two calls do race in practice;
      // logout()'s per-session claim keeps them from both passing its isActiveUser() gate and
      // writing a duplicate audit SessionRecord for one logical removal (bug #77300).
      logout(igniteSession, SessionRecord.LOGOFF_SESSION_TIMEOUT);
   }

   @Override
   public Map<String, IgniteSession> findByIndexNameAndIndexValue(String indexName,
                                                                  String indexValue)
   {
      if(!PRINCIPAL_NAME_INDEX_NAME.equals(indexName)) {
         return Map.of();
      }

      Map<String, IgniteSession> result = new HashMap<>();
      Iterator<Cache.Entry<String, MapSession>> iter = sessions.iterator();

      try {
         while(iter.hasNext()) {
            Cache.Entry<String, MapSession> session = iter.next();
            IgniteSession igniteSession = findIteratedSession(session.getValue());

            // could be out of sync due to session expiration, need to check for null
            if(igniteSession != null && isSessionForUser(igniteSession, indexValue)) {
               result.put(session.getValue().getId(), igniteSession);
            }
         }
      }
      finally {
         Tool.closeIterator(iter);
      }

      return result;
   }

   private boolean isSessionForUser(IgniteSession session, String userName) {
      final Object user = session.getAttribute(RepletRepository.PRINCIPAL_COOKIE);
      return user instanceof SRPrincipal && userName.equals(((SRPrincipal) user).getName());
   }

   @Override
   public void entryAdded(EntryEvent<String, MapSession> event) {
      MapSession session = event.getValue();

      if(session.getId().equals(session.getOriginalId())) {
         LOG.debug("Session created with ID: {}", session.getId());
         sendApplicationEvent(new SessionCreatedEvent(this.getClass().getName(), session));
      }
   }

   @Override
   public void entryRemoved(EntryEvent<String, MapSession> event) {
      MapSession session = event.getOldValue();

      if(session != null) {
         if(session.isExpired()) {
            entryExpired(event);
         }
         else {
            LOG.debug("Session deleted with ID: {}", session.getId());

            // Publish the event using a properly-wrapped IgniteSession so its attributes (the
            // principal, LOGGED_OUT) resolve correctly for consumers like
            // SessionConnectionService -- the bare MapSession from the cache event never carries
            // attributes (they live only in the per-session DistributedMap, see IgniteSession's
            // getAttribute()/setAttribute()), so publishing it directly always produced an
            // event with a null principal (bug #77178). This wrapper is only used for the event
            // payload; it is deliberately NOT passed to the logout() call below -- see that
            // call's own comment and logout()'s javadoc for why this branch's logout() must stay
            // inert.
            IgniteSession igniteSession = new IgniteSession(session, false);
            sendApplicationEvent(new SessionDeletedEvent(this.getClass().getName(), igniteSession));
            logout(session, "");
            purgeSessionAttributesLater(session.getId());
         }
      }
   }

   private void sendApplicationEvent(ApplicationEvent event) {
      try {
         cluster.sendMessage(event);
      }
      catch(Exception e) {
         throw new RuntimeException("Failed to send application event", e);
      }
   }

   @Override
   public void entryExpired(EntryEvent<String, MapSession> event) {
      MapSession session = event.getOldValue();
      LOG.debug("Session expired with ID: {}", session.getId());

      // Wrap the raw MapSession before the per-session attribute map is torn down below, so
      // logout() can actually resolve the principal -- passing the bare MapSession (as before fix
      // round 2) always resolves null (see logout()'s javadoc), silently skipping deregistration
      // for every genuine session expiry (bug #76953, fix round 2). This is safe here (unlike
      // "fixing" entryRemoved()'s "not expired" branch would be): by the time entryExpired() runs,
      // the session is already gone/expiring from the cache regardless of what logout() does, so
      // resolving the principal here only keeps SecurityEngine.users consistent with a removal
      // that has already happened -- it cannot itself force-remove an otherwise-active session.
      // Reuse the same wrapper for the published event (bug #77178) -- publishing it with the
      // raw `session` instead (as before) always produced an event with a null principal/
      // LOGGED_OUT attribute, for the same reason logout() needed the wrapper above.
      IgniteSession igniteSession = new IgniteSession(session, false);
      logout(igniteSession, SessionRecord.LOGOFF_SESSION_TIMEOUT);
      sendApplicationEvent(new SessionExpiredEvent(this.getClass().getName(), igniteSession));
      purgeSessionAttributesLater(session.getId());
   }

   /**
    * Deregisters {@code session}'s principal, if still active. Only works when {@code session}
    * resolves attributes via the per-session DistributedMap (an {@link IgniteSession}) -- passing
    * the bare {@link MapSession} from a cache event (as {@link #entryRemoved}'s "not expired"
    * branch deliberately still does, below) is a no-op, because attribute reads/writes go only
    * through the per-session DistributedMap and never back to the cached MapSession itself.
    *
    * <p>{@link #invalidateSession}, {@link #deleteById}, and {@link #entryExpired} all now pass a
    * freshly-wrapped {@link IgniteSession} instead, so this correctly resolves the principal for
    * those three callers (fix round 2, bug #76953). This is safe for all three: by the time any of
    * them runs, the session is already being (or about to be) removed from the cache regardless of
    * what this method does, so deregistering the principal here only keeps
    * {@code SecurityEngine.users} consistent with a removal that is happening anyway -- it cannot
    * itself cause a still-active session to be force-removed.
    *
    * <p>Do NOT do the same for {@link #entryRemoved}'s "not expired" branch: that branch's own
    * {@code isExpired()} re-check is a per-node, possibly-stale/racy re-derivation of expiry against
    * a session that -- from that node's own disagreement -- may still be genuinely active elsewhere.
    * Making that branch's {@code logout()} call resolve a real principal would let one node's stale
    * view unilaterally force a cluster-wide logout of a still-active session -- the original
    * mechanism this bug is about. Leave it passing the bare {@code MapSession} (inert by
    * construction) unless that branch's classification logic is fixed first.
    */
   private void logout(Session session, String logoffReason) {
      Principal principal = session.getAttribute(RepletRepository.PRINCIPAL_COOKIE);

      if(principal instanceof SRPrincipal srp) {
         // A service principal is rebuilt from a verified token by the service token
         // authentication filter and is never registered by a login. When the plugin request
         // carries no session cookie, the filter stores it in a new throwaway session. That
         // principal carries the browser's identity and session id, so its login key equals the
         // browser's and isActiveUser() below is true exactly when the browser is logged in. The
         // throwaway does not own that login, so its end must not deregister it (bug #81146). The
         // throwaway's own id differs from the client session id in the principal. If the request
         // also carried the browser's cookie, the filter stored the service principal in the
         // browser's own session, whose id equals the client session id; that session does own
         // the login, so it still logs out. Explicit logout and admin kick end service sessions
         // through loggedOut(), not here.
         if(PrincipalClassifier.get().isServicePrincipal(srp) &&
            !Objects.equals(srp.getUser().getSession(), session.getId()))
         {
            // DEBUG, not INFO: a throwaway ends once per cookieless plugin request
            LOG.debug("Ended throwaway service session {} (client session {}) of user {}; " +
                      "login not deregistered", shortId(session.getId()),
                      shortId(srp.getUser().getSession()), principal.getName());
            return;
         }

         String sessionId = session.getId();

         // deleteById() and this node's own entryRemoved()/entryExpired() reaction to the same
         // removal run on different threads and both call this method; isActiveUser() is a
         // check-then-act gate, so without this claim both could pass it and write two LOGOFF
         // audit records from one node (bug #77300). A concurrent second caller skips; a later
         // one is stopped by isActiveUser(), since authenticationService.logout() deregisters the
         // principal synchronously before the claim is released. No lock is held while calling
         // authenticationService.logout().
         if(!loggingOutSessions.add(sessionId)) {
            return;
         }

         // Build the log arguments before logging out, so that nothing after the logout can
         // throw and skip the callers' follow-up work.
         String shortSessionId = shortId(sessionId);
         String shortClientSessionId = shortId(srp.getUser().getSession());
         String reason = logoffReason == null || logoffReason.isEmpty() ?
            "unspecified" : logoffReason;
         String userName = principal.getName();

         try {
            if(securityEngine.isActiveUser(principal)) {
               String remoteHost = srp.getUser().getIPAddress();
               authenticationService.logout(principal, remoteHost, logoffReason);
               LOG.info("Session {} ended ({}); login deregistered for user {} (client " +
                        "session {})", shortSessionId, reason, userName, shortClientSessionId);
            }
            else {
               // DEBUG: deleteById() removes the session, and this node's own entryRemoved()/
               // entryExpired() reaction to that removal reaches here again after the login was
               // already deregistered, so one session end would otherwise log two INFO lines.
               LOG.debug("Session {} ended ({}); login already not active for user {} " +
                         "(client session {})", shortSessionId, reason, userName,
                         shortClientSessionId);
            }
         }
         finally {
            loggingOutSessions.remove(sessionId);
         }
      }
   }

   /**
    * Session ids are bearer-like, so INFO lines carry only a fixed-length prefix, which is still
    * enough to match lines across logs.
    */
   private static String shortId(String id) {
      return id == null ? null : id.length() <= 8 ? id : id.substring(0, 8);
   }

   @Override
   public void entryUpdated(EntryEvent<String, MapSession> event) {
      // no-op
   }

   @EventListener(SessionLoggedOutEvent.class)
   public void loggedOut(SessionLoggedOutEvent event) {
      if(event.isInvalidateSession()) {
         Principal principal = event.getPrincipal();
         Iterator<Cache.Entry<String, MapSession>> iter = sessions.iterator();

         try {
            while(iter.hasNext()) {
               Cache.Entry<String, MapSession> entry = iter.next();
               IgniteSession igniteSession = findIteratedSession(entry.getValue());

               // could be out of sync due to session expiration, need to check for null
               if(igniteSession != null &&
                  principal.equals(igniteSession.getAttribute(RepletRepository.PRINCIPAL_COOKIE)))
               {
                  String sessionId = entry.getValue().getId();

                  // record why the server ends the session, so the SessionDeletedEvent that
                  // follows the removal can tell the browser (a fixed code, never free text)
                  if(event.getEndReason() != null) {
                     igniteSession.setAttribute(SessionEvent.END_REASON_ATTRIBUTE,
                                                event.getEndReason());
                  }

                  withRetry(() -> this.sessions.remove(sessionId));
                  break;
               }
            }
         }
         finally {
            Tool.closeIterator(iter);
         }
      }
   }

   public List<SRPrincipal> getActiveSessions() {
      List<SRPrincipal> result = new ArrayList<>();
      Iterator<Cache.Entry<String, MapSession>> iter = sessions.iterator();

      try {
         while(iter.hasNext()) {
            Cache.Entry<String, MapSession> session = iter.next();
            IgniteSessionRepository.IgniteSession igniteSession =
               findIteratedSession(session.getValue());

            // could be out of sync due to session expiration, need to check for null
            if(igniteSession != null) {
               SRPrincipal principal = igniteSession.getAttribute(RepletRepository.PRINCIPAL_COOKIE);

               if(principal != null) {
                  result.add(principal);
               }
            }
         }
      }
      finally {
         Tool.closeIterator(iter);
      }

      return result;
   }

   public void updatePrincipalRolesAndGroups(IdentityID userID, IdentityID[] newRoles,
                                             String[] newGroups, AuthenticationProvider provider)
   {
      Iterator<Cache.Entry<String, MapSession>> iter = sessions.iterator();

      try {
         while(iter.hasNext()) {
            Cache.Entry<String, MapSession> entry = iter.next();
            IgniteSession igniteSession = findIteratedSession(entry.getValue());

            if(igniteSession != null) {
               updatePrincipalInSession(
                  igniteSession, RepletRepository.PRINCIPAL_COOKIE, userID, newRoles, newGroups,
                  provider);
               updatePrincipalInSession(
                  igniteSession, RepletRepository.EM_PRINCIPAL_COOKIE, userID, newRoles, newGroups,
                  provider);
            }
         }
      }
      finally {
         Tool.closeIterator(iter);
      }
   }

   private void updatePrincipalInSession(IgniteSession session, String cookieKey,
                                         IdentityID userID, IdentityID[] newRoles,
                                         String[] newGroups, AuthenticationProvider provider)
   {
      SRPrincipal principal = session.getAttribute(cookieKey);

      if(principal != null && Tool.equals(principal.getIdentityID(), userID)) {
         principal.setRoles(newRoles);
         principal.setGroups(newGroups);
         principal.updateRoles(provider);
         session.setAttribute(cookieKey, principal);
      }
   }

   public void invalidateSession(String id) {
      final IgniteSession session = this.findById(id);

      if(session != null) {
         withRetry(() -> this.sessions.remove(id));
         sendApplicationEvent(new SessionExpiredEvent(this.getClass().getName(), session));

         // deregister the principal explicitly -- this removal doesn't publish a
         // SessionLoggedOutEvent, and entryRemoved()'s own reaction to the cache removal is a
         // no-op here (see logout()'s javadoc), so nothing else would do it (bug #76953)
         logout(session, "");
      }
   }

   // Every 10 seconds: this pass is what ends an idle session (it deletes the sessions past their
   // timeout), so its period bounds how late the end can be. Every node runs it, but the nodes'
   // phases are arbitrary and can coincide, so the bound is one period, not a fraction of it
   // (Bug #77886: three nodes ran their 20 s passes within 5 s of each other).
   @Scheduled(fixedRate = 10000)
   public void checkSessions() {
      long currentTime = System.currentTimeMillis();
      long protectionExpirationTime = nodeProtectionService.getExpirationTime();
      long protectionRemainingTime = protectionExpirationTime - currentTime;
      boolean protectionExpiring = protectionRemainingTime > 0 &&
         protectionRemainingTime < PROTECTION_EXPIRATION_WARNING_TIME;

      Iterator<Cache.Entry<String, MapSession>> iter = sessions.iterator();

      try {
         while(iter.hasNext()) {
            Cache.Entry<String, MapSession> entry = iter.next();
            MapSession session = entry.getValue();
            Instant lastAccessedTime = session.getLastAccessedTime();
            Duration maxInactiveInterval = session.getMaxInactiveInterval();
            long sessionRemainingTime = lastAccessedTime.toEpochMilli() +
               maxInactiveInterval.toMillis() - currentTime;

            // an expired session is deleted now (findById() re-checks and deletes it) instead of
            // being left for Ignite's TTL; live sessions are read without renewing the TTL
            // (Bug #77886)
            if(sessionRemainingTime <= 0) {
               // one failed deletion must not skip the rest of the pass
               try {
                  findById(session.getId());
               }
               catch(RuntimeException e) {
                  LOG.warn("Failed to delete expired session {}", session.getId(), e);
               }
            }
            else {
               IgniteSession igniteSession = findIteratedSession(session);

               // could be out of sync due to session expiration, need to check for null
               if(igniteSession == null) {
                  continue;
               }

               if(protectionExpiring) {
                  Long lastProtectionWarningTime = igniteSession.getAttribute(LAST_PROTECTION_WARNING_TIME_ATTR);

                  if(lastProtectionWarningTime == null ||
                     (currentTime - lastProtectionWarningTime) >= PROTECTION_EXPIRATION_WARNING_INTERVAL)
                  {
                     igniteSession.setAttribute(LAST_PROTECTION_WARNING_TIME_ATTR, currentTime);
                     sendApplicationEvent(new SessionExpiringSoonEvent(
                        this.getClass().getName(), igniteSession, protectionRemainingTime, true,
                        true));
                  }
               }
               // if protection is no longer expiring then close the dialogs
               // this can happen if some other node was terminated first instead
               // and the protection on this node was extended
               else if(protectionExpirationTime == 0 &&
                  igniteSession.getAttribute(LAST_PROTECTION_WARNING_TIME_ATTR) != null)
               {
                  igniteSession.removeAttribute(LAST_PROTECTION_WARNING_TIME_ATTR);
                  sendApplicationEvent(new SessionExpiringSoonEvent(
                     this.getClass().getName(), igniteSession, protectionRemainingTime, false,
                     true));
               }

               // warn the user if remaining time is less than EXPIRATION_WARNING_TIME
               if(sessionRemainingTime <= SESSION_EXPIRATION_WARNING_TIME) {
                  igniteSession.setAttribute(EXPIRING_SOON_ATTR, true);
                  sendApplicationEvent(new SessionExpiringSoonEvent(
                     this.getClass().getName(), igniteSession, sessionRemainingTime, true,
                     false));
               }
               else if(Boolean.TRUE.equals(igniteSession.getAttribute(EXPIRING_SOON_ATTR))) {
                  igniteSession.removeAttribute(EXPIRING_SOON_ATTR);
                  sendApplicationEvent(new SessionExpiringSoonEvent(
                     this.getClass().getName(), igniteSession, sessionRemainingTime, false,
                     false));
               }
            }
         }
      }
      finally {
         Tool.closeIterator(iter);
      }
   }

   /**
    * Removes the attributes of the sessions that no longer exist, in case their purge was never
    * scheduled or was lost. A session's attributes are removed when its id is not in the sessions
    * cache in two runs in a row and its marker is older than {@link #ORPHAN_GRACE_PERIOD}, so a new
    * session that is not saved yet and the attributes kept for a session that just ended are left
    * alone. Only the master node runs it. The first run on the master also destroys the
    * per-session caches of older versions (Bug #78108).
    */
   @Scheduled(initialDelay = 300000, fixedDelay = 1800000)
   public void sweepSessionAttributes() {
      if(!cluster.isMaster()) {
         orphanSessionIds.clear();
         return;
      }

      try {
         destroyLegacySessionAttributeMaps();
         sweepSessionAttributes(System.currentTimeMillis());
      }
      catch(RuntimeException e) {
         LOG.warn("Failed to remove the attributes of ended sessions", e);
      }
   }

   void sweepSessionAttributes(long currentTime) {
      DistributedMap<SessionAttributeKey, Object> attributes = getSessionAttributes();
      Map<String, Set<SessionAttributeKey>> sessionKeys = new HashMap<>();

      for(SessionAttributeKey key : attributes.keySetWithoutValues()) {
         sessionKeys.computeIfAbsent(key.getSessionId(), k -> new HashSet<>()).add(key);
      }

      Set<String> orphans = new HashSet<>();

      for(Map.Entry<String, Set<SessionAttributeKey>> entry : sessionKeys.entrySet()) {
         String sessionId = entry.getKey();

         if(sessions.containsKey(sessionId)) {
            continue;
         }

         Object created =
            attributes.get(SessionAttributeMap.getKey(sessionId, SESSION_CREATED_KEY));

         if(created instanceof Long time && currentTime - time < ORPHAN_GRACE_PERIOD) {
            continue;
         }

         if(orphanSessionIds.contains(sessionId)) {
            attributes.removeAll(entry.getValue());
         }
         else {
            orphans.add(sessionId);
         }
      }

      orphanSessionIds.clear();
      orphanSessionIds.addAll(orphans);
   }

   /**
    * Ends the sessions of an organization that no longer exists (Bug #79542). Deleting an
    * organization in StyleBI logs its sessions out through an event, but an organization removed
    * in an external provider, or whose event was missed, leaves its sessions and their license
    * slots behind. A session is removed when its organization was found deleted in two runs in a
    * row, so a provider that fails once never ends live sessions; see
    * {@link OrganizationExistence}. It is removed with {@link #deleteById(String)}, so the user
    * is logged out, the license slot is released and the web sockets of the session are closed.
    * Only the master node runs it. The sessions are ended within about two runs (20 seconds) of
    * the organization disappearing, not on their next request.
    */
   @Scheduled(fixedRate = 10000)
   public void sweepDeletedOrganizationSessions() {
      if(!cluster.isMaster()) {
         missingOrganizations.clear();
         return;
      }

      try {
         Map<String, List<String>> sessionIds = new HashMap<>();
         Iterator<Cache.Entry<String, MapSession>> iter = sessions.iterator();

         try {
            while(iter.hasNext()) {
               Cache.Entry<String, MapSession> entry = iter.next();
               IgniteSession igniteSession = findIteratedSession(entry.getValue());

               if(igniteSession == null) {
                  continue;
               }

               Object principal = igniteSession.getAttribute(RepletRepository.PRINCIPAL_COOKIE);

               if(principal instanceof SRPrincipal srp && !isAnonymous(srp)) {
                  String orgId = srp.getOrgId();

                  if(orgId != null && !orgId.isEmpty()) {
                     sessionIds.computeIfAbsent(orgId, k -> new ArrayList<>())
                        .add(entry.getValue().getId());
                  }
               }
            }
         }
         finally {
            Tool.closeIterator(iter);
         }

         Set<String> deleted = sessionIds.isEmpty() ?
            Collections.emptySet() : OrganizationExistence.findDeleted(sessionIds.keySet());
         Set<String> missing = new HashSet<>();

         for(String orgId : deleted) {
            if(!missingOrganizations.contains(orgId)) {
               missing.add(orgId);
               continue;
            }

            LOG.info("Ending {} session(s) of the deleted organization {}",
                     sessionIds.get(orgId).size(), orgId);

            for(String sessionId : sessionIds.get(orgId)) {
               try {
                  deleteById(sessionId);
               }
               catch(RuntimeException e) {
                  LOG.warn("Failed to end session {} of the deleted organization {}",
                           sessionId, orgId, e);
               }
            }
         }

         missingOrganizations.clear();
         missingOrganizations.addAll(missing);
      }
      catch(RuntimeException e) {
         LOG.warn("Failed to end the sessions of deleted organizations", e);
      }
   }

   private static boolean isAnonymous(SRPrincipal principal) {
      String name = principal.getName();
      IdentityID id = name == null ? null : IdentityID.getIdentityIDFromKey(name);
      return id != null && XPrincipal.ANONYMOUS.equals(id.getName());
   }

   /**
    * Destroys the per-session attribute caches that older versions created, in one partition map
    * exchange per batch. The caches of sessions that are still in the sessions cache are kept.
    */
   private void destroyLegacySessionAttributeMaps() {
      if(legacyMapsDestroyed) {
         return;
      }

      List<String> names = cluster.getMapNames(LEGACY_SESSION_ATTRIBUTE_MAP).stream()
         .filter(n -> !sessions.containsKey(n.substring(LEGACY_SESSION_ATTRIBUTE_MAP.length())))
         .toList();

      for(int i = 0; i < names.size(); i += LEGACY_DESTROY_BATCH_SIZE) {
         cluster.destroyReplicatedMaps(
            names.subList(i, Math.min(names.size(), i + LEGACY_DESTROY_BATCH_SIZE)));
      }

      if(!names.isEmpty()) {
         LOG.info("Destroyed {} session attribute caches of an older version", names.size());
      }

      legacyMapsDestroyed = true;
   }

   /**
    * Gets the cache that holds the attributes of all sessions. It is one cache for all sessions,
    * so that creating or ending a session does not start or destroy a cache, which is a
    * cluster-wide partition map exchange (Bug #78108).
    */
   private static DistributedMap<SessionAttributeKey, Object> getSessionAttributes() {
      Cluster cluster = Cluster.getInstance();
      SessionAttributes attributes = sessionAttributes;

      if(attributes == null || attributes.cluster != cluster) {
         attributes = new SessionAttributes(cluster, cluster.getReplicatedMap(SESSION_ATTRIBUTES));
         sessionAttributes = attributes;
      }

      return attributes.map;
   }

   private static void createSessionAttributes(String sessionId) {
      getSessionAttributes().put(
         SessionAttributeMap.getKey(sessionId, SESSION_CREATED_KEY), System.currentTimeMillis());
   }

   /**
    * Schedules the removal of a session's attributes. They are kept for 10 minutes after the
    * session ends, so that the consumers of the session's expired and deleted events can still
    * read them (Bug #77178).
    */
   private static void purgeSessionAttributesLater(String sessionId) {
      if(getSessionAttributeMap(sessionId) != null) {
         Cluster.getInstance().getScheduledExecutor()
            .scheduleWithId("destroy-map-" + sessionId,
                            new PurgeSessionAttributesTask(sessionId), 10, TimeUnit.MINUTES);
      }
   }

   /**
    * Removes the attributes of a session, including its marker.
    */
   static void purgeSessionAttributes(String sessionId) {
      DistributedMap<SessionAttributeKey, Object> attributes = getSessionAttributes();
      attributes.removeAll(attributes.keySetByAffinityKey(sessionId));
   }

   /**
    * Gets the attributes of a session.
    *
    * @param sessionId the session ID.
    *
    * @return the attributes, or {@code null} if the session is unknown or its attributes have
    *         been removed.
    */
   public static DistributedMap<String, Object> getSessionAttributeMap(String sessionId) {
      if(sessionId == null) {
         return null;
      }

      DistributedMap<SessionAttributeKey, Object> attributes = getSessionAttributes();

      if(!attributes.containsKey(SessionAttributeMap.getKey(sessionId, SESSION_CREATED_KEY))) {
         return null;
      }

      return new SessionAttributeMap(attributes, sessionId);
   }

   /**
    * Gets an attribute of an HTTP session by the session's ID, for code that has no request.
    *
    * @param sessionId the session ID.
    * @param name      the name the attribute was set with on the session.
    *
    * @return the value, or {@code null} if the session is unknown or has no such attribute.
    */
   public static Object getSessionAttribute(String sessionId, String name) {
      DistributedMap<String, Object> map = getSessionAttributeMap(sessionId);
      return map == null ? null : map.get(IgniteSession.getAttributeKey(name));
   }

   private String sessionMapName = DEFAULT_SESSION_MAP_NAME;
   private FlushMode flushMode = FlushMode.ON_SAVE;
   private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;
   private Cache<String, MapSession> sessions;
   private final Cluster cluster;
   private SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();
   private final SecurityEngine securityEngine;
   private final AuthenticationService authenticationService;
   private final NodeProtectionService nodeProtectionService;
   private final Set<String> loggingOutSessions = ConcurrentHashMap.newKeySet();
   private final Set<String> orphanSessionIds = new HashSet<>();
   private final Set<String> missingOrganizations = new HashSet<>();
   private boolean legacyMapsDestroyed;

   public static final String DEFAULT_SESSION_MAP_NAME = "spring.session.sessions";
   private static final Logger LOG = LoggerFactory.getLogger(IgniteSessionRepository.class);
   private static final int SAVE_MAX_RETRIES = 3;
   private static final long SAVE_RETRY_DELAY_MS = 200L;
   private static final int SESSION_EXPIRATION_WARNING_TIME = 90000; // 90 seconds, when to start warning the user about session expiring
   private static final int PROTECTION_EXPIRATION_WARNING_TIME = 600000; // 10 minutes, when to start warning the user about protection expiring
   private static final int PROTECTION_EXPIRATION_WARNING_INTERVAL = 120000; // 2 minutes, how often to warn about protection expiring
   private static final String EXPIRING_SOON_ATTR = IgniteSessionRepository.class.getName() + ".expiringSoon";
   private static final String LAST_PROTECTION_WARNING_TIME_ATTR = IgniteSessionRepository.class.getName() + ".lastProtectionWarningTime";
   // One cache holds the attributes of all sessions, keyed by SessionAttributeKey (Bug #78108)
   private static final String SESSION_ATTRIBUTES =
      IgniteSessionRepository.class.getName() + ".sessionAttributes";
   // the key of the marker that a session's attributes exist, holding the time it was created
   static final String SESSION_CREATED_KEY = IgniteSessionRepository.class.getName() + ".created";
   // the name prefix of the per-session attribute caches of older versions
   private static final String LEGACY_SESSION_ATTRIBUTE_MAP =
      IgniteSessionRepository.class.getName() + ".sessionAttributeMap.";
   private static final int LEGACY_DESTROY_BATCH_SIZE = 500;
   private static final long ORPHAN_GRACE_PERIOD = TimeUnit.HOURS.toMillis(1);
   private static volatile SessionAttributes sessionAttributes;

   public final class IgniteSession implements Session {
      IgniteSession(MapSession cached, boolean isNew) {
         this.delegate = cached;
         this.isNew = isNew;
         this.originalId = cached.getId();
         DistributedMap<String, Object> map = getSessionAttributeMap(originalId);

         // could be out of sync due to session expiration, need to check for null (Bug #77306)
         if(map != null &&
            (this.isNew || (IgniteSessionRepository.this.saveMode == SaveMode.ALWAYS)))
         {
            this.delegate.getAttributeNames()
               .forEach(n -> map.put(getAttributeKey(n), cached.getAttribute(n)));
         }
      }

      @Override
      public String getId() {
         return this.delegate.getId();
      }

      @Override
      public String changeSessionId() {
         String oldSessionId = this.originalId;
         String newSessionId = IgniteSessionRepository.this.sessionIdGenerator.generate();
         this.delegate.setId(newSessionId);
         this.sessionIdChanged = true;

         DistributedMap<String, Object> oldMap = getSessionAttributeMap(oldSessionId);

         // could be out of sync due to session expiration, need to check for null (Bug #77306)
         if(oldMap != null) {
            createSessionAttributes(newSessionId);
            DistributedMap<String, Object> newMap = getSessionAttributeMap(newSessionId);

            if(newMap != null) {
               Map<String, Object> entries = new HashMap<>();

               for(Map.Entry<String, Object> entry : oldMap.entrySet()) {
                  entries.put(entry.getKey(), entry.getValue());
               }

               newMap.putAll(entries);
            }
         }

         Principal principal = getAttribute(RepletRepository.PRINCIPAL_COOKIE);

         if(principal instanceof DestinationUserNameProviderPrincipal) {
            ((DestinationUserNameProviderPrincipal) principal).setHttpSessionId(newSessionId);
            setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
         }

         principal = getAttribute(RepletRepository.EM_PRINCIPAL_COOKIE);

         if(principal instanceof DestinationUserNameProviderPrincipal) {
            ((DestinationUserNameProviderPrincipal) principal).setHttpSessionId(newSessionId);
            setAttribute(RepletRepository.EM_PRINCIPAL_COOKIE, principal);
         }

         return newSessionId;
      }

      @Override
      public <T> T getAttribute(String attributeName) {
         DistributedMap<String, Object> map = getSessionAttributeMap(originalId);

         // could be out of sync due to session expiration, need to check for null (Bug #77306)
         if(map == null) {
            return null;
         }

         return (T) map.get(getAttributeKey(attributeName));
      }

      @Override
      public Set<String> getAttributeNames() {
         DistributedMap<String, Object> map = getSessionAttributeMap(originalId);

         // could be out of sync due to session expiration, need to check for null (Bug #77306)
         if(map == null) {
            return Collections.emptySet();
         }

         return map.keySet().stream()
            .filter(key -> key != null && key.startsWith(ATTR_PREFIX))
            .map(key -> key.substring(ATTR_PREFIX.length()))
            .collect(Collectors.toSet());
      }

      @Override
      public void setAttribute(String attributeName, Object attributeValue) {
         if(attributeValue instanceof DestinationUserNameProviderPrincipal &&
            (RepletRepository.PRINCIPAL_COOKIE.equals(attributeName) ||
               RepletRepository.EM_PRINCIPAL_COOKIE.equals(attributeName)))
         {
            ((DestinationUserNameProviderPrincipal) attributeValue).setHttpSessionId(originalId);
         }

         DistributedMap<String, Object> map = getSessionAttributeMap(originalId);

         // could be out of sync due to session expiration, need to check for null (Bug #77306)
         if(map == null) {
            return;
         }

         if(attributeValue == null) {
            map.remove(getAttributeKey(attributeName));
         }
         else {
            map.put(getAttributeKey(attributeName), attributeValue);
         }
      }

      @Override
      public void removeAttribute(String attributeName) {
         DistributedMap<String, Object> map = getSessionAttributeMap(originalId);

         // could be out of sync due to session expiration, need to check for null (Bug #77306)
         if(map != null) {
            map.remove(getAttributeKey(attributeName));
         }
      }

      @Override
      public Instant getCreationTime() {
         return this.delegate.getCreationTime();
      }

      @Override
      public void setLastAccessedTime(Instant lastAccessedTime) {
         this.delegate.setLastAccessedTime(lastAccessedTime);
         this.lastAccessedTimeChanged = true;
         flushImmediateIfNecessary();
      }

      @Override
      public Instant getLastAccessedTime() {
         return this.delegate.getLastAccessedTime();
      }

      @Override
      public void setMaxInactiveInterval(Duration interval) {
         this.delegate.setMaxInactiveInterval(interval);
         this.maxInactiveIntervalChanged = true;
         flushImmediateIfNecessary();
      }

      @Override
      public Duration getMaxInactiveInterval() {
         return this.delegate.getMaxInactiveInterval();
      }

      @Override
      public boolean isExpired() {
         return this.delegate.isExpired();
      }

      MapSession getDelegate() {
         return this.delegate;
      }

      boolean hasChanges() {
         return (this.lastAccessedTimeChanged || this.maxInactiveIntervalChanged);
      }

      void clearChangeFlags() {
         this.isNew = false;
         this.lastAccessedTimeChanged = false;
         this.sessionIdChanged = false;
         this.maxInactiveIntervalChanged = false;
      }

      private void flushImmediateIfNecessary() {
         if(IgniteSessionRepository.this.flushMode == FlushMode.IMMEDIATE) {
            IgniteSessionRepository.this.save(this);
         }
      }

      private static String getAttributeKey(String attributeName) {
         return ATTR_PREFIX + attributeName;
      }

      private final MapSession delegate;
      private boolean isNew;
      private boolean sessionIdChanged;
      private boolean lastAccessedTimeChanged;
      private boolean maxInactiveIntervalChanged;
      private String originalId;
      private static final String ATTR_PREFIX = "IgniteSession.ATTR.";
   }

   private static final class SessionAttributes {
      SessionAttributes(Cluster cluster, DistributedMap<SessionAttributeKey, Object> map) {
         this.cluster = cluster;
         this.map = map;
      }

      private final Cluster cluster;
      private final DistributedMap<SessionAttributeKey, Object> map;
   }

   /**
    * Removes the attributes of a session that has ended, unless the session is in the sessions
    * cache again.
    */
   private static final class PurgeSessionAttributesTask implements Runnable, Serializable {
      PurgeSessionAttributesTask(String sessionId) {
         this.sessionId = sessionId;
      }

      @Override
      public void run() {
         Cluster cluster = ConfigurationContext.getContext().getSpringBean(Cluster.class);

         if(!cluster.getCache(DEFAULT_SESSION_MAP_NAME).containsKey(sessionId)) {
            purgeSessionAttributes(sessionId);
         }
      }

      private final String sessionId;
   }

   // Destroys the per-session attribute cache of an older version. Kept so that such a task that
   // is still in the scheduler can be read.
   private final static class DestroyMapTask implements Runnable, Serializable {
      public DestroyMapTask(String name) {
         this.name = name;
      }

      @Override
      public void run() {
         ConfigurationContext.getContext().getSpringBean(Cluster.class).destroyReplicatedMap(name);
      }

      private final String name;
   }
}
