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
package inetsoft.sree.schedule;

import inetsoft.mv.*;
import inetsoft.mv.fs.FSService;
import inetsoft.mv.fs.internal.ClusterUtil;
import inetsoft.sree.internal.Mailer;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.SimpleMessage;
import inetsoft.sree.security.OrganizationContextHolder;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.util.*;
import inetsoft.web.admin.content.repository.MVSupportService;
import org.apache.ignite.IgniteInterruptedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.io.*;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.*;

/**
 * A schedule action to generate materialized view.
 *
 * @version 10.2
 * @author InetSoft Technology Corp
 */
public class MVAction implements AssetSupport, Cloneable, XMLSerializable, CancelableAction {
   /**
    * Create an empty action.
    */
   public MVAction() {
      super();
   }

   /**
    * A generation action for the specified materialized view.
    */
   public MVAction(MVDef mv) {
      this(mv, null);
   }

   /**
    * A generation action for the specified materialized view.
    */
   public MVAction(MVDef mv, String email) {
      this();
      this.email = email;
      this.mv = mv;

      if(mv != null) {
         mvname = mv.getName();
      }
   }

   /**
    * Get the asset entry.
    */
   @Override
   public AssetEntry getEntry() {
      return getOptionalMV().map(MVDef::getEntry).orElse(null);
   }

   /**
    * Set the asset entry.
    */
   @Override
   public void setEntry(AssetEntry entry) {
      getOptionalMV().ifPresent(m -> m.setEntry(entry));
   }

   // Association MV must be created after regular MV to make sure
   // incremental conditions are applied first
   boolean isSequenced() {
      return getOptionalMV().map(MVDef::isAssociationMV).orElse(false);
   }

   /**
    * Clone the action.
    */
   @Override
   public Object clone() {
      try {
         return super.clone();
      }
      catch(Exception e) {
         LOG.error("Failed to clone object", e);
      }

      return null;
   }

   /**
    * Get the string representation.
    */
   @Override
   public String toString() {
      return "MVAction: " + getMVName();
   }

   /**
    * Get the mv.
    */
   public MVDef getMV() {
      return getOptionalMV().orElse(null);
   }

   private Optional<MVDef> getOptionalMV() {
      return getOptionalMV(false);
   }

   private synchronized Optional<MVDef> getOptionalMV(boolean forceRefresh) {
      if(reloadMv || forceRefresh) {
         if(mv == null && mvname != null) {
            MVManager manager = MVManager.getManager();
            manager.refresh();
            mv = manager.get(mvname);
         }

         reloadMv = false;
      }

      return Optional.ofNullable(mv);
   }

   /**
    * Run this MV internally.
    */
   @Override
   public void run(Principal principal) throws Exception {
      Optional<MVDef> optMv = getOptionalMV(true);

      if(!optMv.isPresent()) {
         LOG.warn("MV definition not found, creation task ignored: {}", mvname);
         return;
      }

      MVDef mv = optMv.get();
      Exception reason = null;
      Map<String, String> statusMap = Cluster.getInstance().getMap("inetsoft.mv.status.map");

      statusMap.put(mv.getName(), "Generating");
      sendChangeMessage(OrganizationManager.getInstance().getCurrentOrgID(principal));

      // Bug #79854, the incremental update stores its read start in the MV file
      long previous = mv.getLastUpdateTime();

      try {
         createMV(principal, mv);
         postCreate(mv, previous);
      }
      catch(CancelledException ex) {
         // cancelled, ignore error
      }
      catch(Exception ex) {
         reason = ex;
      }
      catch(Throwable ex) {
         reason = new RuntimeException(ex);
      }
      finally {
         statusMap.remove(mv.getName());
      }

      if(email != null) {
         String info;
         String mvname = mv.getName();

         if(reason == null && mv.isSuccess()) {
            info = "create " + mvname + " successfully.\n";
         }
         else if(reason == null) {
            info = "create " + mvname + " failed, check the log for details\n";
         }
         else {
            info = "create " + mvname + " failed, " + reason + "\n";
         }

         try {
            Mailer mailer = new Mailer();
            mailer.send(email, "", "Create MVs Reports", info, null);
         }
         catch(Exception ex) {
            LOG.error(
               "Failed to send MV creation report to " + email, ex);
         }
      }

      if(reason != null) {
         throw reason;
      }
   }

   /**
    * Called after createMV to update MVManager.
    */
   private void postCreate(MVDef mv, long previous) {
      MVManager mgr = MVManager.getManager();
      final String name = mv.getName();
      final MVDef existingMv = mgr.get(name);

      if(existingMv != null) {
         mv.setCycle(existingMv.getCycle());
      }
      else {
         // mv deleted while generating
         mgr.remove(mv);
         LOG.debug("MV {} deleted", name);
         return;
      }

      // nothing was built, keep the last update time of the data and don't replace other MVs
      if(!mv.isSuccess()) {
         mgr.add(mv);
         sendChangeMessage(mv.handleUpdatingOrgID());
         return;
      }

      mv.updateLastUpdateTimeAfterCreate(previous, existingMv.getLastUpdateTime());
      mgr.add(mv);

      sendChangeMessage(mv.handleUpdatingOrgID());
      SharedMVUtil.shareCreatedMV(mv);
   }

   private void sendChangeMessage(String orgID) {
      try {
         SimpleMessage message = new SimpleMessage(MVManager.MV_CHANGE_EVENT, orgID);
         Cluster.getInstance().sendMessage(message);
      }
      catch(Exception clusterMessageError) {
         LOG.error("Failed to send task message", clusterMessageError);
      }
   }

   /**
    * Create the MV in this JVM if there is no external scheduler.
    * Otherwise dispatch the job to the schedulers.
    */
   @SuppressWarnings("UnusedParameters")
   private void createMV(Principal principal, MVDef thisMv) throws Throwable {
      if(thisMv != null) {
         MVDef mv = (MVDef) thisMv.clone();
         assert mv != null;

         thisMv.setSuccess(false);
         boolean createInScheduler = Cluster.getInstance().isSchedulerRunning();
         boolean exists = mv.hasData();

         if(createInScheduler) {
            long timeout = ScheduleTask.getTaskTimeout();

            try {
               // Bug #78643, don't marshal the live worksheet (may hold plugin classes the
               // scheduler node's Ignite loader can't resolve); the scheduler fills it from
               // the MV manager in createMV0
               mv.detachWorksheetForDispatch();
               MVCallable creator = new MVCallable(mv, principal);
               mvFuture = Cluster.getInstance().submit(creator, true);
               String message;

               if(timeout > 0) {
                  message = mvFuture.get(timeout, TimeUnit.MILLISECONDS);
               }
               else {
                  message = mvFuture.get();
               }

               if(message == null) {
                  thisMv.setSuccess(true);
                  thisMv.setUpdated(exists);
               }
               else if(CANCELLED.equals(message)) {
                  throw new CancelledException();
               }
               else if(!NOT_CREATED.equals(message)) {
                  throw new RuntimeException(message);
               }
            }
            catch(TimeoutException ex) {
               mvFuture.cancel(true);
               throw new RuntimeException("MV creation timed out after " + (timeout / 1000) +
                                             "s: " + mv.getName(), ex);
            }
            finally {
               mvFuture = null;
            }
         }
         else {
            FSService.refresh();

            CreateResult result = createMV0(mv);

            if(result == CreateResult.CREATED) {
               thisMv.setSuccess(true);
               thisMv.setUpdated(exists);
               ClusterUtil.setUp();
            }
            else if(result == CreateResult.CANCELLED) {
               throw new CancelledException();
            }
         }
      }
   }

   /**
    * Create MV in this JVM.
    * @return whether the MV was built.
    */
   private static CreateResult createMV0(MVDef mv) throws Exception {
      MVManager mgr = MVManager.getManager();

      // fill a cloned mv, so that the cloned mv could be gc-ed in time
      if(mgr.containsMV(mv)) {
         mgr.fill(mv);
      }

      String vs = mv.getVsId();
      CreateResult result;

      try {
         lock.lock();

         while(set.contains(vs)) {
            lockcnd.await(10, TimeUnit.SECONDS);
         }
      }
      finally {
         set.add(vs);
         lock.unlock();
      }

      Cluster.getInstance().lockKey("mv.create." + mv.getName());

      try {
         MVCreator creator = MVTool.newMVCreator(mv);
         runningCreators.put(mv.getName(), creator);

         // false means nothing was built: cancelled, or the sheet or its MV worksheet is gone
         if(creator.create()) {
            result = CreateResult.CREATED;
         }
         else if(creator.isCancelled() || Thread.currentThread().isInterrupted()) {
            result = CreateResult.CANCELLED;
         }
         else {
            result = CreateResult.NOT_CREATED;
         }
      }
      catch(CancelledException ex) {
         // if association mv cancelled (due to hidden column in vpm), don't
         // leave an empty mv
         if(mv.isAssociationMV()) {
            MVSupportService support = MVSupportService.getInstance();
            List<String> name = new ArrayList<>();
            name.add(mv.getName());
            support.dispose(name);
         }

         LOG.debug("MV creation canceled: " + mv.getName(), ex);

         throw ex;
      }
      finally {
         Cluster.getInstance().unlockKey("mv.create." + mv.getName());
         lock.lock();
         set.remove(vs);
         lockcnd.signalAll();
         lock.unlock();

         if(runningCreators.containsKey(mv.getName())) {
            MVCreator creator = runningCreators.remove(mv.getName());
            creator.removeMessageListener();
         }
      }

      return result;
   }

   @Override
   public void parseXML(Element tag) throws Exception {
      Element elem = Tool.getChildNodeByTagName(tag, "MVDef");

      if(elem != null) {
         MVDef mv = new MVDef();
         mv.parseXML(elem);
         this.mv = mv;
         mvname = mv.getName();
      }

      email = Tool.getValue(Tool.getChildNodeByTagName(tag, "email"));
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writeXML(writer, false);
   }

   public void writeXML(PrintWriter writer, boolean refreshMv) {
      writer.print("<Action type=\"MV\" class=\"");
      writer.print(getClass().getName());
      writer.print("\" ");
      writer.println(">");

      Optional<MVDef> optMv = getOptionalMV(refreshMv);
      optMv.ifPresent(mvDef -> mvDef.writeXML(writer));

      if(email != null) {
         writer.print("<email><![CDATA[" + email + "]]></email>");
      }

      writer.println("</Action>");
   }

   @Override
   public boolean equals(Object o) {
      if(this == o) {
         return true;
      }

      if(o == null || getClass() != o.getClass()) {
         return false;
      }

      MVAction mvAction = (MVAction) o;
      return Objects.equals(
         getOptionalMV().orElse(null),
         mvAction.getOptionalMV().orElse(null));
   }

   @Override
   public int hashCode() {
      return Objects.hash(getOptionalMV().orElse(null));
   }

   @Override
   public void cancel() {
      Future<String> future = mvFuture;

      if(future != null) {
         MVCancelledMessage mvCancelledMessage = new MVCancelledMessage(mvname);

         try {
            Cluster.getInstance().sendMessage(mvCancelledMessage);
         }
         catch(Exception e){
            LOG.debug("Failed to send MV cancelled message", e);
         }

         future.cancel(true);
      }

      MVCreator creator = runningCreators.get(mvname);

      if(creator != null) {
         creator.cancel();
      }
   }

   // Bug #78240, doesn't load the mv, the action may be serialized in a job store transaction,
   // which fails if the serialization accesses a cache
   private void writeObject(ObjectOutputStream out) throws IOException {
      out.writeObject(email);
      out.writeObject(getMVName());
   }

   /**
    * Gets the name of the mv without loading it.
    */
   public synchronized String getMVName() {
      return mv != null ? mv.getName() : mvname;
   }

   private void readObject(ObjectInputStream in)
      throws IOException, ClassNotFoundException
   {
      email = (String) in.readObject();
      mvname = (String) in.readObject();
      reloadMv = true;
   }

   private enum CreateResult { CREATED, NOT_CREATED, CANCELLED }

   // executor to create a MV
   private static class MVCallable implements Callable<String>, Serializable {
      MVCallable(MVDef mv, Principal principal) {
         this.mv = mv;
         this.principal = principal;
      }

      // for serialization
      public MVCallable() {
      }

      @Override
      public String call() throws Exception {
         try {
            if(isCanceled()) {
               throw new InterruptedException("Task was cancelled.");
            }

            if(principal != null) {
               ThreadContext.setContextPrincipal(principal);
               String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);

               if(orgId != null) {
                  OrganizationContextHolder.setCurrentOrgId(orgId);
               }
            }

            if(isCanceled()) {
               throw new InterruptedException("Task was cancelled.");
            }

            // make sure services are properly initialized
            Scheduler.getScheduler().initialize();

            // make sure new MV is loaded so it's accessible in createMV0
            MVManager.getManager().refresh();

            if(isCanceled()) {
               throw new InterruptedException("Task was cancelled.");
            }

            // make sure MV created in on-demand is loaded
            FSService.refresh();

            CreateResult result = createMV0(mv);

            if(result == CreateResult.CREATED) {
               if(mv.isSuccess()) {
                  ClusterUtil.setUp();
               }

               return null;
            }

            return result == CreateResult.CANCELLED ? CANCELLED : NOT_CREATED;
         }
         catch(InterruptedException | IgniteInterruptedException ex) {
            return "MV Creation cancelled: " + mv.getName();
         }
         catch(Exception ex) {
            LOG.error("Failed to create MV: {}", mv.getName(), ex);
            throw new Exception("MV Creation failed: " + mv.getName() + " [" + ex + "]");
         }
         finally {
            OrganizationContextHolder.clear();
         }
      }

      private boolean isCanceled() {
         return Thread.currentThread().isInterrupted();
      }

      private MVDef mv;
      private Principal principal;
   }

   // what MVCallable returns when nothing was built and nothing failed
   static final String NOT_CREATED = "MV not created";
   static final String CANCELLED = "MV creation cancelled before the build";
   private static final Set<String> set = new HashSet<>();
   private static final Lock lock = new ReentrantLock(); // wait lock
   private static final Condition lockcnd = lock.newCondition(); // lock condition

   private String mvname;
   // Do NOT access the mv field directly. It needs to be lazily refreshed after deserialization.
   // Only access this field via the getOptionalMV() and getOptionalMV(boolean) methods.
   private MVDef mv;
   private volatile boolean reloadMv = false;
   private String email;
   private volatile Future<String> mvFuture;
   private static final Map<String, MVCreator> runningCreators = new ConcurrentHashMap<>();
   private static final Logger LOG = LoggerFactory.getLogger(MVAction.class);
}
