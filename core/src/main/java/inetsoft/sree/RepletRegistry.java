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
package inetsoft.sree;

import inetsoft.report.PropertyChangeEvent;
import inetsoft.report.internal.Util;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrgIdChangeGuard;
import inetsoft.sree.security.Organization;
import inetsoft.uql.XPrincipal;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import java.beans.PropertyChangeListener;
import java.io.*;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * RepletRegistry handles registration of replets. It loads the registration
 * file from the location specified in the 'replet.repository.file' property.
 *
 * @author InetSoft Technology Corp
 * @version 7.0
 */
public class RepletRegistry implements Serializable {
   /**
    * Add replet event.
    */
   private static final String ADD_REPLET_EVENT = "add_replet";
   /**
    * Add folder event.
    */
   static final String ADD_FOLDER_EVENT = "add_folder";
   /**
    * Rename folder event.
    */
   static final String RENAME_FOLDER_EVENT = "rename_folder";
   /**
    * Remove folder event.
    */
   static final String REMOVE_FOLDER_EVENT = "remove_folder";
   /**
    * Edit cycle event.
    */
   public static final String EDIT_CYCLE_EVENT = "edit_cycle";
   /**
    * Change visibility event.
    */
   public static final String VISIBILITY_EVENT = "change_visibility";
   /**
    * Reload event.
    */
   public static final String RELOAD_EVENT = "reload";
   /**
    * Change event, per-transaction event, which should be fired after the
    * change process is over. It's useful for listeners like to be notified
    * but not care how when replet registry changes.
    */
   public static final String CHANGE_EVENT = "change";
   /**
    * Rename folder alias event.
    */
   static final String RENAME_FOLDER_ALIAS_EVENT = "rename_folder_alias";

   /**
    * Create a new registry.
    */
   public RepletRegistry(String orgID) throws Exception {
      this.orgID = orgID;
      init();
   }

   /**
    * Add property change listener.
    */
   public void addPropertyChangeListener(PropertyChangeListener listener) {
      synchronized(listeners) {
         for(WeakReference<PropertyChangeListener> ref : listeners) {
            PropertyChangeListener obj = ref.get();

            if(listener.equals(obj)) {
               return;
            }
         }

         WeakReference<PropertyChangeListener> ref = new WeakReference<>(listener);
         listeners.add(ref);
      }
   }

   /**
    * Remove property change listener.
    */
   public void removePropertyChangeListener(PropertyChangeListener listener) {
      synchronized(listeners) {
         for(int i = listeners.size() - 1; i >= 0; i--) {
            WeakReference<PropertyChangeListener> ref = listeners.get(i);
            PropertyChangeListener obj = ref.get();

            if(listener.equals(obj)) {
               listeners.remove(i);
               return;
            }
         }
      }
   }

   /**
    * Fire property change event.
    */
   protected void fireEvent(String src, String name, Object oval, Object nval) {
      Vector<WeakReference<PropertyChangeListener>> listeners;

      synchronized(this.listeners) {
         listeners = new Vector<>(this.listeners);
      }

      PropertyChangeEvent evt = new PropertyChangeEvent(Util.getOrgEventSourceID(src, orgID), name, oval, nval);

      fireEventToListeners(listeners, evt, name);

      synchronized(this.listeners) {
         listeners = new Vector<>(getGlobalListeners());
      }

      fireEventToListeners(listeners, evt, name);
   }

   private void fireEventToListeners(Vector<WeakReference<PropertyChangeListener>> listeners,
                                     PropertyChangeEvent evt, String name)
   {
      for(int i = listeners.size() - 1; i >= 0; i--) {
         WeakReference<PropertyChangeListener> ref = listeners.get(i);
         PropertyChangeListener listener = ref.get();

         if(listener == null) {
            listeners.remove(i);
            continue;
         }

         try {
            listener.propertyChange(evt);
         }
         catch(Exception ex) {
            LOG.error("Failed to fire property change event: " + name, ex);
         }
      }
   }

   /**
    * Queue an event of a folder change made while holding this registry's monitor. The events
    * are fired by {@link #firePendingEvents()} once the outermost call has released the monitor.
    * Bug #83369, listeners must not run under the monitor: the RepletEngine listener takes
    * RepletEngine.writeLock, and RepletEngine holds that lock while it calls this registry.
    */
   private void queueEvent(String src, String name, Object oval, Object nval) {
      assert Thread.holdsLock(this);
      pendingEvents.add(new PendingEvent(Thread.currentThread(), src, name, oval, nval));
   }

   /**
    * Fire the events this thread queued, in order, through {@link #fireEvent}, unless this
    * thread still holds the monitor (a nested call), in which case the outermost call fires them.
    * Only this thread's events are taken, so that the listeners have run when its call returns.
    */
   private void firePendingEvents() {
      if(Thread.holdsLock(this)) {
         return;
      }

      List<PendingEvent> events = new ArrayList<>();

      synchronized(this) {
         if(pendingEvents.isEmpty()) {
            return;
         }

         Thread thread = Thread.currentThread();

         for(Iterator<PendingEvent> i = pendingEvents.iterator(); i.hasNext(); ) {
            PendingEvent event = i.next();

            if(event.thread() == thread) {
               events.add(event);
               i.remove();
            }
         }
      }

      for(PendingEvent event : events) {
         fireEvent(event.src(), event.name(), event.oval(), event.nval());
      }
   }

   private record PendingEvent(Thread thread, String src, String name, Object oval, Object nval) {
   }

   private record Change(String folder, String property) {
   }

   /**
    * Reload registry.
    */
   protected void reload() {
      try {
         init();
      }
      catch(Exception ex) {
         LOG.error("Failed to reload registry file", ex);
      }
   }

   /**
    * Check if should always keep uptodate, true to add data change listener.
    */
   protected boolean uptodate() {
      return true;
   }

   /**
    * Init the registry.
    */
   protected synchronized void init() throws Exception {
      DataSpace space = DataSpace.getDataSpace();
      String prop = SreeEnv.getProperty("dashboard.mydashboard.disabled");
      noMyreports = Tool.equals(prop, "true", false);
      String repfiles = SreeEnv.getProperty("replet.repository.file");
      StringTokenizer tokens = new StringTokenizer(repfiles, ";", false);

      LocalChanges changes = getLocalChanges();
      // clear out the current in memory copy
      folders.clear();
//      filemap.clear();
//      filefoldermap.clear();

      // always add root folder
      getFolderMap().put("/", "/");
      long readDate = STALE_DATE;
      String readDigest = STALE_DIGEST;

      try {
         // taken before the content is read, so that a commit landing during the read leaves date
         // older than what was read and the next save() reads storage again (Bug #76977)
         long lastModified = space.getLastModified(null, getRegistryPath());
         String digest = space.getDigest(null, getRegistryPath());

         while(tokens.hasMoreTokens()) {
            String repfile = getRegistryPath(Tool.convertUserFileName(tokens.nextToken()));

            if(uptodate()) {
               addChangeListener(space, null, repfile);
            }

            try(InputStream repository = space.getInputStream(null, repfile)) {
               if(repository == null) {
                  LOG.debug("Repository XML file not found: {}", repfile);
                  continue;
               }

               load(repository);
            }
         }

         readDate = lastModified;
         readDigest = digest;
      }
      catch(Exception ex) {
         LOG.error("Failed to initialize the registry", ex);
      }
      finally {
         // a copy that was not read completely counts as behind storage
         date = readDate;
         storedDigest = readDigest;
         loaded = date != 0;

         // always add My Reports folder
         if(!getFolderMap().containsKey(Tool.MY_DASHBOARD)) {
            getFolderMap().put(Tool.MY_DASHBOARD, Tool.MY_DASHBOARD);
            getFolderContextmap().put(Tool.MY_DASHBOARD, new FolderContext(Tool.MY_DASHBOARD));
         }

         applyLocalChanges(changes);
      }
   }

   /**
    * Gets the changes made to this copy since it was last read from or written to storage.
    */
   synchronized LocalChanges getLocalChanges() {
      return storedState == null ?
         new LocalChanges() : storedState.diff(getFolderMap(), getFolderContextmap());
   }

   /**
    * Records the copy just read from storage and applies the unsaved local changes over it, so
    * that reading a commit made by another node never discards them (Bug #76977).
    */
   synchronized void applyLocalChanges(LocalChanges changes) {
      storedState = new StoredState(getFolderMap(), getFolderContextmap());
      changes.applyTo(getFolderMap(), getFolderContextmap());
   }

   private String getRegistryPath(String originPath) {
      if(!Tool.isEmptyString(orgID)) {
         return orgID + "/" + originPath;
      }

      return originPath;
   }

   protected void addChangeListener(DataSpace space, String dir, String file) {
      dmgr.addChangeListener(space, dir, file, changeListener);
   }

   protected void load(InputStream repository) throws Exception {
      Tool.safeParseXMLBySAX(repository, new XMLHandler());
   }

   protected boolean isUserRegistry() {
      return false;
   }

   /**
    * Check if is valid replet node.
    */
   protected boolean isValidRepletNode(Attributes attributes) {
      return true;
   }

   /**
    * Get all folder names.
    *
    * @return all folder names.
    */
   public String[] getAllFolders() {
      return getAllFolders(noMyreports);
   }

   /**
    * Get all folder names.
    *
    * @param publicOnly <tt>true</tt> if only include pulic folder.
    * @return all folder names.
    */
   public synchronized String[] getAllFolders(boolean publicOnly) {
      List<String> fns = new ArrayList<>();
      Iterator<String> it = getFolderMap().keySet().iterator();

      for(int i = 0; i < getFolderMap().size() && it.hasNext(); i++) {
         fns.add(it.next());
      }

      if(publicOnly) {
         fns.remove(Tool.MY_DASHBOARD);
      }

      return fns.toArray(new String[0]);
   }

   /**
    * Remove the folder and all the replets inside it.
    *
    * @param folderName folder.
    * @return true if remove successfully.
    */
   public boolean removeFolder(String folderName) {
      return removeFolder(folderName, true, false);
   }

   /**
    * Remove the folder and all the replets inside it.
    */
   public boolean removeFolder(String folderName, boolean transaction,
                               boolean saveBeforeEvent, boolean fireEvent)
   {
      try {
         return removeFolder0(folderName, transaction, saveBeforeEvent, fireEvent);
      }
      finally {
         firePendingEvents();
      }
   }

   private synchronized boolean removeFolder0(String folderName, boolean transaction,
                                              boolean saveBeforeEvent, boolean fireEvent)
   {
      if("/".equals(folderName) || Tool.MY_DASHBOARD.equals(folderName)) {
         return false;
      }

      String prefix = folderName + "/";
      List<String> list = new ArrayList<>(getFolderMap().keySet());
      boolean changed = false;

      for(String folder : list) {
         if(folder.equals(folderName) || folder.startsWith(prefix)) {
            // fireEvent is false only for the purge of an organization that is removed, which
            // is never saved and must not be refused (IdentityService.updateRepletRegistry)
            if(fireEvent) {
               checkWritable();
               recordFolder(folder, false);
            }

            getFolderMap().remove(folder);
            changed = true;

            if(fireEvent) {
               queueEvent("registry_" + (folder.equals(folderName) && transaction),
                          REMOVE_FOLDER_EVENT, folder, folder);
            }
         }
      }

      if(changed && transaction) {
         if(saveBeforeEvent) {
            try{
               save();
            }
            catch (Exception e) {
               OrgIdChangeGuard.OrganizationChangingException refusal = findRefusal(e);

               // the folders were not removed, the caller must not report success (Bug #85203)
               if(refusal != null) {
                  throw refusal;
               }

               LOG.warn("Failed to save registry", e);
            }
         }

         if(fireEvent) {
            queueEvent("registry_", CHANGE_EVENT, null, null);
         }
      }

      getFolderContextmap().remove(folderName);

      return true;
   }

   public boolean removeFolder(String folderName, boolean transaction, boolean saveBeforeEvent) {
      return removeFolder(folderName, transaction, saveBeforeEvent, true);
   }

   /**
    * Add a new folder.
    *
    * @param folder the folder.
    * @return true if add successfully.
    */
   public boolean addFolder(String folder) {
      return addFolder(folder, true);
   }

   /**
    * Add a new folder.
    *
    * @param folder the folder.
    * @return true if add successfully.
    */
   public boolean addFolder(String folder, boolean fireEvent) {
      return addFolder(folder, true, fireEvent);
   }

   /**
    * Add a new folder.
    */
   private boolean addFolder(String folder, boolean transaction, boolean fireEvent) {
      try {
         return addFolder0(folder, transaction, fireEvent);
      }
      finally {
         firePendingEvents();
      }
   }

   private synchronized boolean addFolder0(String folder, boolean transaction, boolean fireEvent)
   {
      if(folder == null || folder.isEmpty()) {
         return false;
      }

      // flag to check whether folder+contents already exists
      // if the folder is an exact duplicate (folder name + folder contents
      // are the same), set to true
      // if the folder is not an exact duplicate, set boolean to false
      boolean exactDuplicate = false;

      if(getFolderMap().containsKey(folder)) {
         // @by stevenkuo bug1418949929088 2015-1-9
         // added a conditional that checks the current folder path
         // with the pre-existing folder in the system.
         // if they're the same folder name + content, it means it does not have to be
         // recreated and should continue up the folderpath until the it reaches the root
         String f = getFolderMap().get(folder);

         if(Arrays.equals(getFolders(folder), (getFolders(f)))) {
            exactDuplicate = true;
         }
         else {
            return false;
         }
      }

      if(!exactDuplicate) {
         checkWritable();
         recordFolder(folder, true);
         getFolderMap().put(folder, folder);

         if(fireEvent) {
            queueEvent("registry_" + transaction, ADD_FOLDER_EVENT, folder, folder);
         }

         if(transaction && fireEvent) {
            queueEvent("registry_", CHANGE_EVENT, null, null);
         }
      }

      int idx = folder.lastIndexOf('/');

      // create parents
      if(idx > 0) {
         folder = folder.substring(0, idx);
         return addFolder(folder, transaction);
      }

      return true;
   }

   /**
    * Get sub folders of a folder.
    */
   public String[] getFolders(String folder) {
      return getFolders(folder, noMyreports);
   }

   /**
    * Get sub folders of a folder.
    */
   public synchronized String[] getFolders(String folder, boolean publicOnly) {
      boolean root = folder == null || folder.equals("/");
      Iterator<String> iterator = getFolderMap().keySet().iterator();
      List<String> result = new ArrayList<>();

      while(iterator.hasNext()) {
         String tfolder = iterator.next();
         int index = tfolder.lastIndexOf('/');

         if(index == -1 && root) {
            result.add(tfolder);
         }
         else if(index != -1 &&
            Tool.equals(folder, tfolder.substring(0, index))) {
            result.add(tfolder);
         }
      }

      if(!root || publicOnly) {
         result.remove(Tool.MY_DASHBOARD);
      }

      return result.toArray(new String[0]);
   }

   /**
    * Change folder name.
    *
    * @param oldFolderName old folder name.
    * @param newFolderName new folder name.
    */
   public String changeFolder(String oldFolderName, String newFolderName) {
      return changeFolder(oldFolderName, newFolderName, null);
   }

   /**
    * Change folder name.
    *
    * @param oldFolderName old folder name.
    * @param newFolderName new folder name.
    */
   public String changeFolder(String oldFolderName, String newFolderName, Principal principal) {
      try {
         return changeFolder0(oldFolderName, newFolderName, principal);
      }
      finally {
         firePendingEvents();
      }
   }

   private synchronized String changeFolder0(String oldFolderName, String newFolderName,
                                             Principal principal)
   {
      Catalog catalog = Catalog.getCatalog();

      if(oldFolderName == null) {
         return catalog.getString("common.repletRegistry.oldNameNull");
      }

      if(newFolderName == null) {
         return catalog.getString("common.repletRegistry.folderNameNull");
      }

      if(oldFolderName.equals(newFolderName)) {
         return "true";
      }

      // Bug #77721, the subfolders would be renamed under the new name, which itself lies under
      // the old folder, and the folder would be left with no parent.
      if(Tool.isDescendantPath(oldFolderName, newFolderName)) {
         return catalog.getString("common.folder.moveIntoItself", oldFolderName);
      }

      if(getFolderMap().containsKey(newFolderName)) {
         return catalog.getString("common.repletRegistry.folderExist", newFolderName);
      }

      if(SUtil.isDefaultVSGloballyVisible(principal) && principal != null &&
         !Tool.equals(((XPrincipal) principal).getOrgId(), Organization.getDefaultOrganizationID()) &&
         !getFolderMap().contains(oldFolderName) &&
         getFolderMap().contains(oldFolderName)) {
         return catalog.getString("common.writeAuthority", Organization.getDefaultOrganizationID());
      }

      checkWritable();
      String oprefix = oldFolderName + "/";
      List<String> all = new ArrayList<>(getFolderMap().keySet());
      boolean changed = false;

      for(String oname : all) {
         if(oname.equals(oldFolderName) || oname.startsWith(oprefix)) {
            String nname = newFolderName + oname.substring(oldFolderName.length());
            renameFolder(oname, nname, oname.equals(oldFolderName));
            changed = true;
         }
      }

      if(changed) {
         queueEvent("registry_", CHANGE_EVENT, null, null);
      }

      return "true";
   }

   /**
    * Rename folder.
    */
   private synchronized void renameFolder(String ofolder, String nfolder, boolean transaction) {
      recordFolder(ofolder, false);
      recordFolder(nfolder, true);
      getFolderMap().remove(ofolder);
      getFolderMap().put(nfolder, nfolder);
      FolderContext context = getFolderContextmap().get(ofolder);
      getFolderContextmap().remove(ofolder);

      if(context != null) {
         context.setName(nfolder);
         getFolderContextmap().put(nfolder, context);
         recordAlias(nfolder, context.getAlias());
         recordDescription(nfolder, context.getDescription());
         String favorites = context.getFavoritesUser();
         recordContext(nfolder, "favorites", c -> favorites.equals(c.getFavoritesUser()));
      }

      // only called by changeFolder0, which fires the queued events after releasing the monitor
      queueEvent("registry_" + transaction, RENAME_FOLDER_EVENT, ofolder, nfolder);
   }

   /**
    * Get the number of folders registered in the registry.
    */
   public int getFolderCount() {
      return getFolderMap().size();
   }

   protected FolderContext getFolderContext(String name) {
      return getFolderContextmap().get(name);
   }

   /**
    * Set the folder alias.
    *
    * @param name  folder name.
    * @param alias folder alias.
    */
   public void setFolderAlias(String name, String alias) {
      setFolderAlias(name, alias, false);
   }

   /**
    * Set the folder alias and fires rename_folder_event
    *
    * @param name  folder name.
    * @param alias folder alias.
    */
   public void setFolderAlias(String name, String alias, boolean fireEvent) {
      changeFolderContext(name, context -> context.setAlias(alias),
                          () -> recordAlias(name, alias));

      // outside the monitor, as the listeners must not run under it (Bug #83369)
      if(fireEvent) {
         fireEvent("registry_true", RENAME_FOLDER_ALIAS_EVENT, name, alias);
      }
   }

   /**
    * Changes the context of a folder, creating the context if the folder has none.
    */
   private synchronized void changeFolderContext(String name, Consumer<FolderContext> change,
                                                 Runnable record)
   {
      checkWritable();
      record.run();
      FolderContext context = getFolderContext(name);

      if(context == null) {
         context = new FolderContext(name);
         getFolderContextmap().put(name, context);
      }

      change.accept(context);
   }

   /**
    * Get the description of a folder.
    *
    * @param name folder name.
    * @return folder description.
    */
   public String getFolderAlias(String name) {
      FolderContext context = getFolderContext(name);

      if(context != null) {
         return context.getAlias();
      }

      return null;
   }

   /**
    * Set the folder descriptions.
    *
    * @param name        folder name.
    * @param description folder descriptions.
    */
   public void setFolderDescription(String name, String description) {
      changeFolderContext(name, context -> context.setDescription(description),
                          () -> recordDescription(name, description));
   }

   /**
    * Get the description of a folder.
    *
    * @param name folder name.
    * @return folder description.
    */
   public String getFolderDescription(String name) {
      DefaultContext context = getFolderContext(name);

      if(context != null) {
         return context.getDescription();
      }

      return null;
   }

   /**
    * add principal to folder's favoritesUser.
    *
    * @param name    replet name.
    */
   public void addFolderFavoritesUser(String name, String principal) {
      changeFolderContext(name, context -> context.addFavoritesUser(principal),
                          () -> recordFavorite(name, principal, true));
   }

   public synchronized void deleteFolderFavoritesUser(String name, String principal) {
      if(getFolderContext(name) != null) {
         changeFolderContext(name, context -> context.deleteFavoritesUser(principal),
                             () -> recordFavorite(name, principal, false));
      }
   }

   /**
    * Get Folder's favoritesUser
    *
    * @param name replet name.
    * @return favoritesUser
    */
   public String getFolderFavoritesUser(String name) {
      FolderContext context = getFolderContext(name);

      if(context != null) {
         return context.getFavoritesUser();
      }

      return "";
   }

   /**
    * Check if is a folder.
    */
   public boolean isFolder(String folder) {
      return getFolderMap().containsKey(folder);
   }

   /**
    * Get registry path to save.
    */
   protected String getRegistryPath() {
      String path = SreeEnv.getProperty("replet.repository.file");
      int index = path.lastIndexOf(';');
      return index >= 0 ? getRegistryPath(path.substring(index + 1)) : getRegistryPath(path);
   }

   /**
    * Whether registry file exist.
    */
   protected boolean registryFileExist() {
      return DataSpace.getDataSpace().exists(null, getRegistryPath());
   }

   /**
    * Save the registry to a registry file.
    */
   public void save() throws Exception {
      try {
         save0();
      }
      finally {
         firePendingEvents();
      }
   }

   private synchronized void save0() throws Exception {
      try {
         writeRegistry();
      }
      catch(Exception ex) {
         if(findRefusal(ex) != null) {
            // another save of this copy already wrote the changes, so they were made
            if(isStored()) {
               unsavedChanges.remove(Thread.currentThread());
               return;
            }

            revertUnsavedChanges();
         }

         // after any other failure the changes are kept for the next save (Bug #76977)
         unsavedChanges.remove(Thread.currentThread());
         throw ex;
      }

      unsavedChanges.remove(Thread.currentThread());
   }

   private void writeRegistry() throws Exception {
      assert Thread.holdsLock(this);
      // Bug #79856, a save during or just after an id change of the organization would recreate
      // the registry file that the change moved away, and be lost
      OrgIdChangeGuard.checkWritable(orgID);
      DataSpace space = DataSpace.getDataSpace();
      String repfile = getRegistryPath();
      // Bug #76977, each cluster node keeps its own copy and writes the whole file, so saves of
      // the file are serialized across the cluster and a copy that is behind storage is reloaded
      // (keeping its unsaved changes) before it is written. The lock is always taken while holding
      // this registry's monitor, and only here (the change listener's init() never takes it), so
      // nothing done while holding it may fire an event, call a listener or wait for a monitor.
      Lock lock = Cluster.getInstance().getLock(SAVE_LOCK_PREFIX + repfile);
      boolean reloaded = false;
      lock.lock();

      try {
         // Bug #77339, the digest and not the last modified time tells whether storage changed
         // since this copy read or wrote it, as two commits can share the same millisecond
         if(!loaded || !Objects.equals(space.getDigest(null, repfile), storedDigest)) {
            // repository.xml exists in the data space but wasn't loaded, or was saved by another
            // node since it was loaded, so reload the registry
            if(space.exists(null, repfile)) {
               reload();
               reloaded = true;

               if(date == STALE_DATE) {
                  // the copy now holds only part of the stored file, so writing it would drop
                  // the rest. Its unsaved changes are kept, and the next save reads again.
                  throw new Exception("Failed to re-read repository.xml before saving; not " +
                                      "saved to avoid overwriting other nodes' changes");
               }
            }

            loaded = true;
         }

         int idx = repfile.lastIndexOf('.');
         String repb = ((idx > 0) ? repfile.substring(0, idx) : repfile) + ".bak";

         try(InputStream istream = space.getInputStream(null, repfile)) {
            if(istream != null) {
               space.withOutputStream(null, repb, ostream -> Tool.fileCopy(istream, ostream));
            }
         }
         catch(Throwable exc) {
            throw new Exception("Failed to save repository.xml", exc);
         }

         dmgr.removeChangeListener(space, getRegistryDir(), getRegistryFileName(), changeListener);

         try {
            // change-detection digest of the registry file, not a security use.
            // nosemgrep: java.lang.security.audit.crypto.use-of-md5.use-of-md5
            MessageDigest written = MessageDigest.getInstance("MD5");
            // digest of the bytes this copy wrote, so that a commit of another writer landing
            // before the token would be read is not taken for this copy's own
            space.withOutputStream(null, repfile, out -> {
               DigestOutputStream digestOut = new DigestOutputStream(out, written);
               save(digestOut);
               digestOut.flush();
            });
            date = space.getLastModified(null, repfile);
            storedDigest = toDigestString(written.digest());
            storedState = new StoredState(getFolderMap(), getFolderContextmap());
         }
         catch(Throwable exc) {
            throw new Exception("Failed to save repository.xml", exc);
         }
         finally {
            if(uptodate()) {
               dmgr.addChangeListener(space, getRegistryDir(), getRegistryFileName(), changeListener);
            }
         }
      }
      finally {
         lock.unlock();
      }

      if(reloaded) {
         queueEvent("registry_", RELOAD_EVENT, null, null);
         queueEvent("registry_", CHANGE_EVENT, null, null);
      }
   }

   /**
    * Refuses a change of this copy during an id change of the organization, before it is made.
    * The changes the calling thread made and has not saved yet are undone, as its save would be
    * refused too.
    */
   private void checkWritable() {
      assert Thread.holdsLock(this);

      try {
         OrgIdChangeGuard.checkWritable(orgID);
      }
      catch(OrgIdChangeGuard.OrganizationChangingException ex) {
         revertUnsavedChanges();
         throw ex;
      }
   }

   /**
    * Records that the calling thread added or removed a folder, until its next save().
    */
   private void recordFolder(String folder, boolean exists) {
      // the context of a removed folder is not written
      Map<Change, Predicate<StoredState>> changes = unsavedChanges.get(Thread.currentThread());

      if(!exists && changes != null) {
         changes.keySet().removeIf(change -> change.folder().equals(folder));
      }

      record(folder, "folder", stored -> stored.hasFolder(folder) == exists);
   }

   private void recordAlias(String folder, String alias) {
      recordContext(folder, "alias", context -> Objects.toString(alias, "")
         .equals(Objects.toString(context.getAlias(), "")));
   }

   private void recordDescription(String folder, String description) {
      recordContext(folder, "description", context -> Objects.toString(description, "")
         .equals(Objects.toString(context.getDescription(), "")));
   }

   private void recordFavorite(String folder, String principal, boolean favorite) {
      recordContext(folder, "favorite:" + principal, context -> favorite ==
         Arrays.asList(context.getFavoritesUser().split("\\^_\\^")).contains(principal));
   }

   private void recordContext(String folder, String property, Predicate<FolderContext> written) {
      record(folder, property, stored -> stored.hasContext(folder, written));
   }

   private void record(String folder, String property, Predicate<StoredState> written) {
      assert Thread.holdsLock(this);
      unsavedChanges.computeIfAbsent(Thread.currentThread(), thread -> new HashMap<>())
         .put(new Change(folder, property), written);
   }

   /**
    * Determines if storage holds what the calling thread changed. This copy may not hold it any
    * more, as the refusal of another thread's change of the same folder resets the folder.
    */
   private boolean isStored() {
      Map<Change, Predicate<StoredState>> changes = unsavedChanges.get(Thread.currentThread());
      // an id change moves the file away, and then nothing is stored under this organization
      return changes != null && registryFileExist() &&
         changes.values().stream().allMatch(written -> written.test(storedState));
   }

   /**
    * Bug #85203, a refused change must not stay in this copy, where a later save would write it.
    * Only the folders that the calling thread changed are reset to what is stored, the unsaved
    * changes of others are kept (Bug #76977). The queued events of the calling thread are dropped.
    */
   private void revertUnsavedChanges() {
      Thread thread = Thread.currentThread();
      Map<Change, Predicate<StoredState>> changes = unsavedChanges.remove(thread);

      if(changes == null) {
         return;
      }

      changes.keySet().forEach(change -> storedState.revert(change.folder(), getFolderMap(),
                                                            getFolderContextmap()));
      pendingEvents.removeIf(event -> event.thread() == thread);
   }

   /**
    * Gets the folders to copy to the registry of another organization, see
    * {@link #leaveOutRefusedChanges}.
    */
   public synchronized String[] getFoldersToCopy() {
      return getFolderMapToCopy().keySet().toArray(new String[0]);
   }

   synchronized Map<String, String> getFolderMapToCopy() {
      Map<String, String> copy = new HashMap<>(getFolderMap());
      leaveOutRefusedChanges(copy, new HashMap<>());
      return copy;
   }

   synchronized Map<String, FolderContext> getFolderContextmapToCopy() {
      Map<String, FolderContext> copy = new HashMap<>(getFolderContextmap());
      leaveOutRefusedChanges(new HashMap<>(), copy);
      return copy;
   }

   /**
    * Bug #85203, during an id change the unsaved changes of other threads will be refused, so
    * they must not be copied. Only the given copies are changed, the threads can still save them
    * if the id change fails.
    */
   private void leaveOutRefusedChanges(Map<String, String> folders,
                                       Map<String, FolderContext> contexts)
   {
      if(!OrgIdChangeGuard.isBlocked(orgID)) {
         return;
      }

      unsavedChanges.forEach((thread, changes) -> {
         if(thread != Thread.currentThread()) {
            changes.keySet().forEach(
               change -> storedState.revert(change.folder(), folders, contexts));
         }
      });
   }

   private static OrgIdChangeGuard.OrganizationChangingException findRefusal(Throwable ex) {
      for(Throwable cause = ex; cause != null; cause = cause.getCause()) {
         if(cause instanceof OrgIdChangeGuard.OrganizationChangingException refusal) {
            return refusal;
         }
      }

      return null;
   }

   public synchronized void shutdown() {
      DataSpace space = DataSpace.getDataSpace();
      dmgr.removeChangeListener(space, getRegistryDir(), getRegistryFileName(), changeListener);
   }

   protected String getRegistryDir() {
      return null;
   }

   protected String getRegistryFileName() {
      String path = SreeEnv.getProperty("replet.repository.file");
      int index = path.lastIndexOf(';');
      return index >= 0 ? getRegistryPath(path.substring(index + 1)) : getRegistryPath(path);
   }

   /**
    * Get the last modified.
    */
   protected long getLastModified() {
      if(date == -2L) {
         DataSpace space = DataSpace.getDataSpace();
         String repfile = getRegistryPath();
         date = space.getLastModified(null, repfile);
      }

      return date;
   }

   /**
    * Encodes a digest the way the blob storage does for {@link DataSpace#getDigest}.
    */
   private static String toDigestString(byte[] digest) {
      StringBuilder digestString = new StringBuilder();

      for(byte b : digest) {
         digestString.append(String.format("%02x", ((int) b) & 0xff));
      }

      return digestString.toString();
   }

   /**
    * Save the registry to a specific stream.
    *
    * @param stream the registry stream.
    */
   private synchronized void save(OutputStream stream) throws IOException {
      try {
         PrintWriter writer =
            new PrintWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));

         writer.println("<?xml version=\"1.0\"  encoding=\"UTF-8\"?>");
         writer.println("<Registry>");
         writer.println("<Version>" + FileVersions.REPOSITORY + "</Version>");

         writeFoldersAndProtos(writer);
         writer.println("</Registry>");
         writer.flush();
      }
      catch(Throwable ex) {
         throw new IOException("Failed to save registry file", ex);
      }
   }

   /**
    * Write folder.
    */
   protected synchronized void writeFoldersAndProtos(PrintWriter writer) {
      for(String folder : folders.keySet()) {
         if(folder.isEmpty()) {
            continue;
         }

         String alias = getFolderAlias(folder);
         writer.print("<Replet name=\"" + Tool.escape(folder) + "\"" +
                         (alias == null ? "" : " alias=\"" + Tool.escape(alias) + "\"") +
                         " orgID=\"" + orgID + "\" folder=\"true\"" +
                         " favoritesUser=\"" + Tool.escape(getFolderFavoritesUser(folder)) + "\"" + ">");

         if(getFolderDescription(folder) != null) {
            writer.print("<![CDATA[" + getFolderDescription(folder) + "]]>");
         }

         writer.println("</Replet>");
      }
   }

   synchronized Hashtable<String, String> getFolderMap() {
      if(!folders.containsKey(Tool.MY_DASHBOARD)) {
         folders.put(Tool.MY_DASHBOARD, Tool.MY_DASHBOARD);
      }

      if(!folders.containsKey("/")) {
         folders.put("/", "/");
      }

      return folders;
   }

   synchronized Hashtable<String, FolderContext> getFolderContextmap() {
     if(!foldercontextmap.containsKey(Tool.MY_DASHBOARD)) {
        foldercontextmap.put(Tool.MY_DASHBOARD, new FolderContext(Tool.MY_DASHBOARD));
     }

      return foldercontextmap;
   }

   static Vector<WeakReference<PropertyChangeListener>> getGlobalListeners() {
      return ConfigurationContext.getContext().computeIfAbsent(GLOBAL_LISTENERS, k -> new Vector<>());
   }

   /**
    * Data change listener.
    */
   private final DataChangeListener changeListener = e -> {
      LOG.debug(e.toString());

      try {
         if(isUserRegistry()) {
            reload();
         }
         else {
            init();
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to re-initialize registry", ex);
      }

      // @by jasonshobe, need to get lock on the registry prior to firing
      // event to prevent deadlock introduced by DataCycleManager
      synchronized(RepletRegistry.this) {
         fireEvent("registry_", RELOAD_EVENT, null, null);
         fireEvent("registry_", CHANGE_EVENT, null, null);
      }
   };

   /**
    * User replet registry.
    */
   final static class UserRepletRegistry extends RepletRegistry {
      UserRepletRegistry(String user) throws Exception {
         super(user == null ? null : IdentityID.getIdentityIDFromKey(user).getOrgID());
         this.user = user;
         init0();
      }

      @Override
      protected void init() {
         // ignore until user is assigned
      }

      @Override
      protected boolean uptodate() {
         return SUtil.isCluster() || "true".equals(System.getProperty("ScheduleServer"));
      }

      @Override
      protected boolean isUserRegistry() {
         return true;
      }

      private void init0() throws Exception {
         LocalChanges changes = getLocalChanges();
         // clear out the current in memory copy
         folders.clear();
//         filemap.clear();
//         filefoldermap.clear();

         boolean read = false;

         try {
            load();
            read = true;
         }
         finally {
            if(!read) {
               // a copy that was not read completely counts as behind storage
               date = STALE_DATE;
               storedDigest = STALE_DIGEST;
            }

            // always add My Reports folder
            if(!folders.containsKey(Tool.MY_DASHBOARD)) {
               folders.put(Tool.MY_DASHBOARD, Tool.MY_DASHBOARD);
            }

            if(!folders.containsKey("/")) {
               folders.put("/", "/");
            }

            applyLocalChanges(changes);
         }

         if(uptodate()) {
            addChangeListener(DataSpace.getDataSpace(), getRegistryDir(),
               getRegistryFileName());
         }
      }

      synchronized void load() throws Exception {
         String file = getRegistryPath();
         long lastModified = 0;
         String digest = null;

         try {
            DataSpace space = DataSpace.getDataSpace();
            // taken before the content is read, as in init() (Bug #76977)
            lastModified = space.getLastModified(null, file);
            digest = space.getDigest(null, file);

            if(!space.exists(null, file)) {
               return;
            }

            try(InputStream input = space.getInputStream(null, file)) {
               if(input == null) {
                  return;
               }

               load(input);
            }
         }
         finally {
            date = lastModified;
            storedDigest = digest;
            loaded = date != 0;
         }
      }

      private String getUser() {
         return user;
      }

      @Override
      protected String getRegistryPath() {
         return getRegistryDir() + getRegistryFileName();
      }

      @Override
      protected String getRegistryDir() {
         IdentityID userID = IdentityID.getIdentityIDFromKey(getUser());
         return "portal" + File.separator + userID.orgID + File.separator + userID.name + File.separator +
            "my dashboard" + File.separator;
      }

      @Override
      protected String getRegistryFileName() {
         return "repository.xml";
      }

      @Override
      protected boolean isValidRepletNode(Attributes attributes) {
         String name = attributes.getValue("name");
         String folder = SUtil.getFolder(name);
         return SUtil.isMyReport(folder);
      }

      /**
       * Fire property change event.
       */
      @Override
      protected void fireEvent(String src, String name, Object oval,
                               Object nval) {
         String user = getUser();
         src = src + "^" + user;
         super.fireEvent(src, name, oval, nval);
      }

      @Override
      protected synchronized void reload() {
         String file = getRegistryPath();

         try {
            // Bug #77339, compare digests, as a commit can share the millisecond of the last one
            String ndigest = DataSpace.getDataSpace().getDigest(null, file);

            if(!Objects.equals(ndigest, storedDigest)) {
               init0();
            }
         }
         catch(Exception ex) {
            LOG.error("Failed to reload registry file", ex);
         }
      }

      private final String user;
   }

   /**
    * The folders and folder contexts of a registry as last read from or written to storage.
    */
   private static final class StoredState {
      StoredState(Map<String, String> folders, Map<String, FolderContext> contexts) {
         this.folders = new HashSet<>(folders.keySet());
         contexts.forEach((name, context) -> this.contexts.put(name, copyContext(context)));
      }

      /**
       * Gets the changes of an in-memory copy relative to this stored state.
       */
      LocalChanges diff(Map<String, String> folders, Map<String, FolderContext> contexts) {
         LocalChanges changes = new LocalChanges();
         changes.localFolders.addAll(folders.keySet());

         folders.forEach((folder, value) -> {
            if(!this.folders.contains(folder)) {
               changes.addedFolders.put(folder, value);
            }
         });

         for(String folder : this.folders) {
            if(!folders.containsKey(folder)) {
               changes.removedFolders.add(folder);
            }
         }

         contexts.forEach((name, context) -> {
            if(!isSameContext(this.contexts.get(name), context)) {
               changes.changedContexts.put(name, copyContext(context));
            }
         });

         for(String name : this.contexts.keySet()) {
            if(!contexts.containsKey(name)) {
               changes.removedContexts.add(name);
            }
         }

         return changes;
      }

      boolean hasFolder(String name) {
         return folders.contains(name);
      }

      boolean hasContext(String name, Predicate<FolderContext> test) {
         FolderContext context = contexts.get(name);
         return hasFolder(name) && context != null && test.test(context);
      }

      /**
       * Sets a folder of an in-memory copy back to what is stored.
       */
      void revert(String name, Map<String, String> folders, Map<String, FolderContext> contexts) {
         if(this.folders.contains(name)) {
            folders.put(name, name);
         }
         else {
            folders.remove(name);
         }

         FolderContext stored = this.contexts.get(name);

         if(stored != null) {
            contexts.put(name, copyContext(stored));
         }
         else {
            contexts.remove(name);
         }
      }

      private static boolean isSameContext(FolderContext context1, FolderContext context2) {
         return context1 != null && context2 != null &&
            Objects.equals(context1.getName(), context2.getName()) &&
            Objects.equals(context1.getAlias(), context2.getAlias()) &&
            Objects.equals(context1.getDescription(), context2.getDescription()) &&
            Objects.equals(context1.getFavoritesUser(), context2.getFavoritesUser());
      }

      private final Set<String> folders;
      private final Map<String, FolderContext> contexts = new HashMap<>();
   }

   /**
    * The changes made to an in-memory copy of a registry since it was last read from or written
    * to storage, applied again over a copy read from storage.
    */
   private static final class LocalChanges {
      void applyTo(Map<String, String> folders, Map<String, FolderContext> contexts) {
         // a removed folder takes the folders inside it along, as removeFolder does
         for(String folder : removedFolders) {
            String prefix = folder + "/";
            folders.keySet().removeIf(name -> name.equals(folder) ||
               name.startsWith(prefix) && !localFolders.contains(name));
         }

         addedFolders.forEach((folder, value) -> {
            folders.put(folder, value);

            // create parents, as addFolder does
            for(int idx = folder.lastIndexOf('/'); idx > 0; idx = folder.lastIndexOf('/', idx - 1)) {
               String parent = folder.substring(0, idx);
               folders.putIfAbsent(parent, parent);
            }
         });

         removedContexts.forEach(contexts::remove);
         changedContexts.forEach((name, context) -> contexts.put(name, copyContext(context)));
      }

      private final Set<String> localFolders = new HashSet<>();
      private final Map<String, String> addedFolders = new HashMap<>();
      private final Set<String> removedFolders = new HashSet<>();
      private final Map<String, FolderContext> changedContexts = new HashMap<>();
      private final Set<String> removedContexts = new HashSet<>();
   }

   private static FolderContext copyContext(FolderContext context) {
      FolderContext copy =
         new FolderContext(context.getName(), context.getDescription(), context.getAlias());
      String favoritesUser = context.getFavoritesUser();

      if(!favoritesUser.isEmpty()) {
         copy.addFavoritesUser(favoritesUser);
      }

      return copy;
   }

   class XMLHandler extends DefaultHandler {
      @Override
      public void characters(char[] ch, int start, int length) {
         String str = new String(ch, start, length);

         if(context != null && !"\n".equals(str)) {
            if(!buffer.isEmpty()) {
               cdatabuf.append(str);
            }
            else {
               String desc = context.getDescription();
               desc = desc == null ? str : desc + str;
               context.setDescription(desc);
            }
         }
      }

      @Override
      public void startElement(String uri, String localName, String ename, Attributes attrs) {
         if("Replet".equals(ename)) {
            if(!isValidRepletNode(attrs)) {
               return;
            }

            String name = attrs.getValue("name");
            String alias = attrs.getValue("alias");
            String favoritesUser = attrs.getValue("favoritesUser");

            if(SUtil.isMyReport(name)) {
               if(!getFolderMap().containsKey(Tool.MY_DASHBOARD)) {
                  getFolderMap().put(Tool.MY_DASHBOARD, Tool.MY_DASHBOARD);
               }
            }

            String fstr = attrs.getValue("folder");

            if("true".equals(fstr)) {
               if(!getFolderMap().containsKey(name)) {
                  getFolderMap().put(name, name);
               }

               this.context = new FolderContext(name, "", alias);
               this.context.addFavoritesUser(favoritesUser);
               getFolderContextmap().put(name, (FolderContext) this.context);
               return;
            }

            // process replet
            String pfolder = SUtil.getFolder(name);

            if(!getFolderMap().containsKey(pfolder)) {
               getFolderMap().put(pfolder, pfolder);
            }
         }
         else if("Request".equals(ename) || !buffer.isEmpty()) {
            put(ename, attrs, true);
         }
      }

      @Override
      public void endElement(String uri, String localName, String name) {
         if(!cdatabuf.isEmpty()) {
            buffer.append("<![CDATA[").append(cdatabuf).append("]]>");
            cdatabuf.setLength(0);
         }

         if(context != null && ("Request".equals(name) || !buffer.isEmpty())) {
            put(name, null, false);

            if("Request".equals(name)) {
               try {
                  Document doc =
                     Tool.parseXML(new StringReader(buffer.toString()));

                  if(doc != null) {
                     RepletRequest request = new RepletRequest();
                     request.parseXML((Element) doc.getFirstChild());
                     list.add(request);
                  }
               }
               catch(Exception ex) {
                  LOG.error("Failed to parse replet request", ex);
               }

               buffer.setLength(0);
            }
         }
      }

      private void put(String name, Attributes attrs, boolean start) {
         if(!start) {
            buffer.append("</").append(name).append(">");
         }
         else {
            buffer.append("<").append(name);

            for(int i = 0; i < attrs.getLength(); i++) {
               buffer.append(" ").append(attrs.getQName(i)).append("=\"")
                  .append(Tool.escape(attrs.getValue(i))).append("\"");
            }

            buffer.append(" >");
         }
      }

      private DefaultContext context = null;
      private final StringBuffer buffer = new StringBuffer();
      private final StringBuffer cdatabuf = new StringBuffer();
      private final ArrayList<RepletRequest> list = new ArrayList<>();
   }

   private boolean noMyreports = false; // true to disable My Reports
   private final String orgID;
   // events queued under the monitor, see queueEvent(); guarded by this
   private final List<PendingEvent> pendingEvents = new ArrayList<>();
   // what each thread changed since its last save(), and whether a stored state holds it;
   // guarded by this
   private final transient Map<Thread, Map<Change, Predicate<StoredState>>> unsavedChanges =
      new WeakHashMap<>();
   // folder names -> folder name
   protected Hashtable<String, String> folders = new Hashtable<>();
   // folder name -> a context of a folder
   private final Hashtable<String, FolderContext> foldercontextmap = new Hashtable<>();
   protected final Vector<WeakReference<PropertyChangeListener>> listeners = new Vector<>();
   protected DataChangeListenerManager dmgr = new DataChangeListenerManager();
   protected long date = -2L; // last modified
   protected boolean loaded;
   // digest of repository.xml as this copy last read or wrote it, null if it did not exist
   protected String storedDigest = STALE_DIGEST;
   // what this copy last read from or wrote to storage, to tell its unsaved changes
   private transient StoredState storedState;

   private static final String SAVE_LOCK_PREFIX = RepletRegistry.class.getName() + ".save:";
   // date of a copy that is behind storage whatever storage holds, as no stored file has it
   private static final long STALE_DATE = -3L;
   // digest of a copy that is behind storage whatever storage holds: neither null (no file) nor
   // any stored digest, which are hexadecimal
   private static final String STALE_DIGEST = "stale";

   static final String GLOBAL_LISTENERS = RepletRegistry.class.getName() + ".globalListeners";
   private static final Logger LOG = LoggerFactory.getLogger(RepletRegistry.class);
}
