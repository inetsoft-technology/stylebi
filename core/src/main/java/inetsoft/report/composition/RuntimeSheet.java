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
package inetsoft.report.composition;

import com.davidehrmann.vcdiff.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationContextHolder;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.util.*;
import inetsoft.util.swap.*;
import inetsoft.web.json.TypedPropertyMapWrapper;
import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * RuntimeSheet represents a abstract runtime sheet in editing time.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public abstract class RuntimeSheet {
   /**
    * Get max idle time.
    * @return max idle time.
    */
   public static long getMaxIdleTime() {
      long maxIdle = Integer.parseInt(SreeEnv.getProperty("asset.max.idle"));
      String sessionTimeoutProperty = SreeEnv.getProperty("http.session.timeout");

      if(sessionTimeoutProperty != null && !sessionTimeoutProperty.isEmpty()) {
         try {
            long sessionTimeout = TimeUnit.SECONDS.toMillis(Long.parseLong(sessionTimeoutProperty));
            maxIdle = Math.min(sessionTimeout, maxIdle);
         }
         catch(NumberFormatException e) {
            if(LOG.isDebugEnabled()) {
               LOG.warn("Invalid value of http.session.timeout property: {}", sessionTimeoutProperty, e);
            }
            else {
               LOG.warn("Invalid value of http.session.timeout property: {}", sessionTimeoutProperty);
            }
         }
      }

      return maxIdle;
   }

   /**
    * The default heartbeat timeout, in milliseconds (3 minutes). This is also the minimum: a
    * runtime sheet is reaped by WorksheetEngine.RecycleTask, which sweeps every three minutes,
    * so a shorter window cannot be honoured any more precisely than the sweep and is raised to
    * this value. No viewsheet.heartbeat.timeout entry ships in defaults.properties, so this
    * constant is the only place the default lives.
    */
   public static final long DEFAULT_HEARTBEAT_TIMEOUT = 180000L;

   /**
    * How long a sheet may go without a heartbeat before it stops holding the edit lock of its
    * asset, in milliseconds. The client sends a heartbeat every 25 seconds, so a live editor is
    * well within it. It is shorter than the heartbeat timeout so that the editor of a dead browser
    * or node does not block other users until the sheet is recycled (Bug #82355). Raising
    * viewsheet.heartbeat.timeout keeps sheets open longer but intentionally does not change this.
    */
   static final long LOCK_HEARTBEAT_TIMEOUT = 120000L;

   /**
    * Get the heartbeat timeout in milliseconds. A runtime sheet is considered
    * timed out if no heartbeat has been received within this window. Defaults
    * to DEFAULT_HEARTBEAT_TIMEOUT; configurable via the "viewsheet.heartbeat.timeout"
    * property. Read on each call so it can be retuned without a restart.
    *
    * <p>A value that is not a number, and one that is below DEFAULT_HEARTBEAT_TIMEOUT, are both
    * reported and replaced by DEFAULT_HEARTBEAT_TIMEOUT. The property can therefore only ever
    * lengthen the window; see DEFAULT_HEARTBEAT_TIMEOUT for why a shorter one is not honoured.
    *
    * @return the heartbeat timeout in milliseconds, never less than DEFAULT_HEARTBEAT_TIMEOUT.
    */
   public static long getHeartbeatTimeout() {
      String property = SreeEnv.getProperty("viewsheet.heartbeat.timeout");

      if(property != null) {
         try {
            long configured = Long.parseLong(property);

            if(configured < DEFAULT_HEARTBEAT_TIMEOUT) {
               // the silently-overridden case is the one an operator is more likely to hit,
               // since shortening the timeout is the usual reason to touch the property at all
               warnHeartbeatTimeout(
                  property,
                  "viewsheet.heartbeat.timeout value \"{}\" is below the minimum of {} ms, " +
                  "using {} ms; the heartbeat window cannot be shorter than the recycle sweep " +
                  "interval",
                  property, DEFAULT_HEARTBEAT_TIMEOUT, DEFAULT_HEARTBEAT_TIMEOUT);

               return DEFAULT_HEARTBEAT_TIMEOUT;
            }

            forgetHeartbeatTimeoutWarning();
            return configured;
         }
         catch(NumberFormatException ex) {
            warnHeartbeatTimeout(
               property,
               "Invalid viewsheet.heartbeat.timeout value \"{}\", using the default of {} ms",
               property, DEFAULT_HEARTBEAT_TIMEOUT);

            return DEFAULT_HEARTBEAT_TIMEOUT;
         }
      }

      forgetHeartbeatTimeoutWarning();
      return DEFAULT_HEARTBEAT_TIMEOUT;
   }

   /**
    * Report a viewsheet.heartbeat.timeout value that is not being used as configured, but only
    * when it differs from the value most recently reported for the current organization.
    * getHeartbeatTimeout() is reached from isTimeout(), which RecycleTask calls once per open
    * sheet on every sweep, so an unconditional warning repeats in proportion to the number of
    * open sheets.
    *
    * <p>The suppression is per organization because the property is: SreeEnv resolves it
    * through an inetsoft.org.&lt;orgid&gt;. override when one exists, and RecycleTask sweeps
    * every open sheet of every organization in the same pass. A single global key would let the
    * first organization to report a value silence every other organization that happens to have
    * configured the same one.
    *
    * @param property the raw property value, used to suppress a repeat of the same complaint.
    */
   private static void warnHeartbeatTimeout(String property, String format, Object... args) {
      if(!Objects.equals(lastWarnedHeartbeatTimeout.put(warningOrgId(), property), property)) {
         LOG.warn(format, args);
      }
   }

   /**
    * Drop the current organization's suppression state once the property is honoured again, so
    * that a value which is corrected and later reintroduced is reported a second time rather
    * than applied in silence. This runs on every heartbeat check; removing an absent key is a
    * lookup that touches no lock.
    */
   private static void forgetHeartbeatTimeoutWarning() {
      lastWarnedHeartbeatTimeout.remove(warningOrgId());
   }

   /**
    * The organization the warning state is keyed on. Only ever a suppression key, so a context
    * that cannot produce one must not fail the timeout read that asked for it.
    */
   private static String warningOrgId() {
      try {
         String orgId = OrganizationManager.getInstance().getCurrentOrgID();
         return orgId == null ? "" : orgId;
      }
      catch(Exception ex) {
         return "";
      }
   }

   /**
    * Check whether a heartbeat timestamp is older than the configured timeout.
    */
   static boolean isHeartbeatExpired(long heartbeat, long now) {
      return heartbeat < now - getHeartbeatTimeout();
   }

   /**
    * Constructor.
    */
   public RuntimeSheet() {
      super();
      this.contextPrincipal = (XPrincipal) ThreadContext.getContextPrincipal();

      try {
         this.max = Integer.parseInt(SreeEnv.getProperty("asset.max.undoes"));
      }
      catch(Exception ex) {
         this.max = 10;
      }

      point = -1;
      savePoint = 0;
      editable = true;
      isLockProcessed = false;
      points = new XSwappableSheetList(this.contextPrincipal);

      access(true);
   }

   RuntimeSheet(RuntimeSheetState state, ObjectMapper mapper) {
      entry = loadXml(new AssetEntry(), state.getEntry());
      user = loadXPrincipal(state.getUser());
      contextPrincipal = loadXPrincipal(state.getContextPrincipal());
      editable = state.isEditable();

      List<String> statePoints = state.getPoints();

      if(statePoints != null) {
         points = new XSwappableSheetList(contextPrincipal);

         for(int i = 0; i < statePoints.size(); i += 2) {
            points.add(loadSheet(statePoints.get(i), statePoints.get(i + 1)));
         }
      }

      point = state.getPoint();
      max = state.getMax();
      savePoint = state.getSavePoint();
      eid = state.getEid();
      id = state.getId();
      socketSessionId = state.getSocketSessionId();
      socketUserName = state.getSocketUserName();
      lowner = state.getLowner();
      isLockProcessed = state.isLockProcessed();
      disposed = state.isDisposed();
      prop = loadPropMap(state.getProp(), mapper);
      previousURL = state.getPreviousURL();

      // Safe fallback: toSheet() will overwrite with the authoritative value from accessTimeMap
      // when one exists. Without this, accessed == 0 and isTimeout() evicts immediately.
      access(true);
   }

   /**
    * Access the runtime sheet.
    *
    * @param updateAccessTime <code>true</code> to update the access time
    */
   public void access(boolean updateAccessTime) {
      heartbeat = System.currentTimeMillis();

      if(updateAccessTime) {
         accessed = heartbeat;
      }
   }

   /**
    * Check if a heartbeat was received within the specified time. An open composer tab sends
    * one every 25 seconds, so a runtime sheet that has been quiet for longer was most likely
    * abandoned by a reload or a closed tab and is only waiting to time out.
    *
    * @param within the window, in milliseconds.
    */
   public boolean isBeating(long within) {
      return System.currentTimeMillis() - heartbeat <= within;
   }

   /**
    * Get last accessed time.
    */
   public long getLastAccessed() {
      return accessed;
   }

   void setAccessed(long accessed) {
      this.accessed = accessed;
   }

   /**
    * Check if the runtime sheet is timeout.
    * @return <tt>true</tt> if time out, <tt>false</tt> otherwise.
    */
   public boolean isTimeout() {
      long now = System.currentTimeMillis();

      // timeout if no heartbeat within the configured window (default 3 minutes)
      if(isHeartbeatExpired(heartbeat, now)) {
         return true;
      }

      long idle = now - accessed;
      return idle > getMaxIdleTime0();
   }

   /**
    */
   protected long getMaxIdleTime0() {
      return getMaxIdleTime();
   }

   /**
    * Get the asset entry.
    * @return the asset entry of the runtime sheet.
    */
   public AssetEntry getEntry() {
      return entry;
   }

   /**
    * Set the asset entry.
    * @param entry the specified asset entry.
    */
   public void setEntry(AssetEntry entry) {
      this.entry = entry;
   }

   /**
    * Get the user.
    * @return the user of the runtime sheet.
    */
   public Principal getUser() {
      return user;
   }

   /**
    * Check if is editable.
    * @return <tt>true</tt>if editable, <tt>false</tt> otherwise.
    */
   public boolean isEditable() {
      return editable;
   }

   /**
    * Set the editable option.
    * @param editable <tt>true</tt>if editable, <tt>false</tt> otherwise.
    */
   public void setEditable(boolean editable) {
      this.editable = editable;
   }

   /**
    * Check if is lock processed.
    * @return <tt>true</tt>if is lock processed, <tt>false</tt> otherwise.
    */
   public boolean isLockProcessed() {
      return isLockProcessed;
   }

   /**
    * Set the lock processed.
    */
   public void setLockProcessed() {
      isLockProcessed = true;
   }

   /**
    * Get the lock owner of the asset entry.
    * @return the lock owner of runtime sheet, <tt>null</tt> if not
    * locked by others.
    */
   public String getLockOwner() {
      return lowner;
   }

   /**
    * Set the lock owner of the asset entry.
    * @param lowner the specified lock owner.
    */
   public void setLockOwner(String lowner) {
      this.lowner = lowner;
   }

   /**
    * Check if matches a user.
    * @param user the specified user.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   public boolean matches(Principal user) {
      return Tool.equals(this.user, user);
   }

   /**
    * Get the container viewsheet id.
    * @return the container viewsheet id.
    */
   public String getEmbeddedID() {
      return eid;
   }

   /**
    * Set the embedded viewsheet id.
    * @param eid the specified original viewsheet id.
    */
   public void setEmbeddedID(String eid) {
      this.eid = eid;
   }

   /**
    * Get the sheet id.
    * @return the sheet id.
    */
   public String getID() {
      return id;
   }

   /**
    * Set the sheet id.
    * @param id the specified sheet id.
    */
   public void setID(String id) {
      this.id = id;
   }

   public String getSocketSessionId() {
      return socketSessionId;
   }

   public void setSocketSessionId(String socketSessionId) {
      this.socketSessionId = socketSessionId;
   }

   public String getSocketUserName() {
      return socketUserName;
   }

   public void setSocketUserName(String socketUserName) {
      this.socketUserName = socketUserName;
   }

   /**
    * Replace a check point for undo.
    * @param sheet the specified sheet.
    * @return current point.
    */
   public synchronized int replaceCheckpoint(AbstractSheet sheet) {
      if(disposed) {
         return -1;
      }

      final XSwappableSheetList points = this.points;

      if(points.size() == 0) {
         return addCheckpoint(sheet);
      }

      int index = points.size() - 1;
      sheet.reset();
      points.set(index, sheet);
      return index;
   }

   /**
    * Drop the whole undo/redo history and restart it from {@code sheet}, marked as the save
    * point. For a sheet that was just re-read from storage, so undo/redo can never restore a
    * pre-reload (stale) state.
    * @param sheet the freshly loaded sheet.
    * @return current point.
    */
   public synchronized int resetCheckpoints(AbstractSheet sheet) {
      final XSwappableSheetList points = this.points;

      if(disposed || points == null) {
         return -1;
      }

      points.clear();
      setCurrent(points, -1);
      int current = addCheckpoint(sheet);
      savePoint = current;
      return current;
   }

   /**
    * Add a check point for undo.
    * @param sheet the specified sheet.
    * @return current point.
    */
   public synchronized int addCheckpoint(AbstractSheet sheet) {
      final CheckpointState state = getCheckpointState();
      final XSwappableSheetList points = state.points();
      final int point = state.point();

      for(int i = points.size() - 1; point >= 0 && i > point; i--) {
         points.remove(i);

         // clear save point is required
         if(savePoint == i) {
            savePoint = -1;
         }
      }

      if(points.size() == max) {
         points.remove(0);
         savePoint -= 1;
      }

      sheet.reset();
      points.add(sheet);
      setCurrent(points, points.size() - 1);

      return getCurrent();
   }

   /**
    * Drop the whole undo/redo history and restart it from {@code sheet}, without the monitor of
    * this sheet: the caller may hold the sandbox lock, and an export or undo holds the monitor
    * while it waits for that lock (Bug #85228). The new list is complete before it is published.
    * The save point is not changed.
    * @param sheet the specified sheet.
    */
   void restartCheckpoints(AbstractSheet sheet) {
      final XSwappableSheetList list = new XSwappableSheetList(contextPrincipal);
      sheet.reset();
      list.add(sheet);

      synchronized(CHECKPOINT_LOCK) {
         if(!disposed) {
            points = list;
            point = 0;
            return;
         }
      }

      list.dispose();
   }

   /**
    * Get the checkpoint list together with its current point. Only the thread that holds the
    * monitor changes a published list, but {@link #restartCheckpoints} may replace it at any
    * time, so read both once, and store the new point with {@link #setCurrent}.
    */
   CheckpointState getCheckpointState() {
      synchronized(CHECKPOINT_LOCK) {
         return new CheckpointState(points, point);
      }
   }

   /**
    * Set the current point, unless the history was restarted since {@code list} was read.
    */
   void setCurrent(XSwappableSheetList list, int point) {
      synchronized(CHECKPOINT_LOCK) {
         if(points == list) {
            this.point = point;
         }
      }
   }

   /**
    * Get the check point count.
    * @return the point count.
    */
   public int size() {
      final XSwappableSheetList points = this.points;
      return points == null ? 0 : points.size();
   }

   /**
    * Get current check point.
    * @return current check point index.
    */
   public int getCurrent() {
      return point;
   }

   /**
    * Get save point.
    * @return save point index.
    */
   public int getSavePoint() {
      return savePoint;
   }

   /**
    * set save point.
    * @param savePoint point index.
    */
   public void setSavePoint(int savePoint) {
      this.savePoint = savePoint;
   }

   /**
    * Dispose the runtime sheet.
    */
   public synchronized void dispose() {
      final XSwappableSheetList points;

      synchronized(CHECKPOINT_LOCK) {
         points = this.points;
         this.points = null;
         disposed = true;
      }

      if(points != null) {
         points.dispose();
      }
   }

   /**
    * Called after the sheet was rebuilt from its saved state in the cluster cache and put in
    * this node's local map, for example because the node that held it died. It runs outside
    * the cache lock, so it may make cluster calls.
    */
   void restored() {
   }

   /**
    * Called after the sheet was rebuilt from its saved state, outside the cache lock, to rebuild
    * runtime data that the saved state does not contain.
    */
   void refillListInputs() {
   }

   /**
    * Check if is disposed.
    * @return <tt>true</tt> if disposed, <tt>false</tt> otherwise.
    */
   public boolean isDisposed() {
      return disposed;
   }

   /**
    * Get a property of the sheet.
    * @param key the name of the property.
    * @return the value of the property.
    */
   public Object getProperty(String key) {
      return key == null ? null : prop.get(key);
   }

   /**
    * Set a property of the sheet.
    * @param key the name of the property.
    * @param value the value of the property, <tt>null</tt> to remove the
    * property.
    */
   public void setProperty(String key, Object value) {
      if(key == null) {
         return;
      }

      if(value == null) {
         prop.remove(key);
      }
      else {
         prop.put(key, value);
      }
   }

   /**
    * Set the previous url of a report opened by hyperlink.
    */
   public void setPreviousURL(String previousURL) {
      this.previousURL = previousURL;
   }

   /**
    * Get the previous url.
    */
   public String getPreviousURL() {
      return this.previousURL;
   }

   /**
    * Undo one point.
    * @param clist the specified changed assembly list.
    * @return true if sheet was undone, false otherwise
    */
   public abstract boolean undo(ChangedAssemblyList clist);

   /**
    * Redo one point.
    * @param clist the specified changed assembly list.
    * @return true if sheet was redone, false otherwise
    */
   public abstract boolean redo(ChangedAssemblyList clist);

   /**
    * Rollback last changes.
    */
   public abstract void rollback();

   /**
    * Get the contained sheet.
    * @return the contained sheet.
    */
   public abstract AbstractSheet getSheet();

   /**
    * Get the mode of this runtime sheet.
    * @return the mode of this runtime sheet.
    */
   public abstract int getMode();

   /**
    * Check if is a runtime sheet.
    * @return <tt>true</tt> if a runtime sheet, <tt>false</tt>
    * otherwise.
    */
   public abstract boolean isRuntime();

   /**
    * Check if is a preview runtime sheet.
    * @return <tt>true</tt> if a preview runtime sheet, <tt>false</tt>
    * otherwise.
    */
   public abstract boolean isPreview();

   abstract RuntimeSheetState saveState(ObjectMapper mapper);

   synchronized void saveState(RuntimeSheetState state, ObjectMapper mapper) {
      final CheckpointState checkpoints = getCheckpointState();
      final XSwappableSheetList points = checkpoints.points();
      state.setEntry(saveXml(entry));
      if(user instanceof XPrincipal xuser) {
         state.setUser(saveXml(xuser));
      }

      state.setContextPrincipal(saveXml(contextPrincipal));
      state.setEditable(editable);

      if(points != null) {
         List<String> values = new ArrayList<>();

         for(int i = 0; i < points.size(); i++) {
            String[] classAndXml = points.getXmlForState(i);

            if(classAndXml != null) {
               values.add(classAndXml[0]);
               values.add(classAndXml[1]);
            }
         }

         state.setPoints(values);
      }

      state.setPoint(checkpoints.point());
      state.setMax(max);
      state.setSavePoint(savePoint);
      state.setEid(eid);
      state.setId(id);
      state.setSocketSessionId(socketSessionId);
      state.setSocketUserName(socketUserName);
      state.setLowner(lowner);
      state.setLockProcessed(isLockProcessed);
      state.setDisposed(disposed);
      state.setProp(savePropMap(prop, mapper));
      state.setPreviousURL(previousURL);
   }

   String saveXml(XMLSerializable value) {
      return saveXml(value, XMLSerializable::writeXML);
   }

   String saveXml(XPrincipal value) {
      return saveXml(value, XPrincipal::writeXML);
   }

   private <T> String saveXml(T value, BiConsumer<T, PrintWriter> fn) {
      if(value == null) {
         return null;
      }

      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      fn.accept(value, writer);
      writer.flush();
      return buffer.toString();
   }

   String saveJson(Object value, ObjectMapper mapper) {
      if(value == null) {
         return null;
      }

      try {
         return mapper.writeValueAsString(value);
      }
      catch(Exception e) {
         LOG.error("Failed to save runtime sheet properties", e);
         return null;
      }
   }

   private static AbstractSheet loadSheet(String className, String xml) {
      try {
         AbstractSheet sheet =
            (AbstractSheet) Class.forName(className).getConstructor().newInstance();
         return loadXml(sheet, xml);
      }
      catch(Exception e) {
         LOG.error("Failed to load sheet", e);
         return null;
      }
   }

   static <T extends XMLSerializable> T loadXml(T value, String xml) {
      if(xml == null) {
         return null;
      }

      try {
         Document document = Tool.parseXML(new StringReader(xml));
         value.parseXML(document.getDocumentElement());
         return value;
      }
      catch(Exception e) {
         LOG.error("Failed to load value", e);
      }

      return null;
   }

   private static XPrincipal loadXPrincipal(String xml) {
      if(xml == null) {
         return null;
      }

      try {
         Document document = Tool.parseXML(new StringReader(xml));
         SRPrincipal principal = new SRPrincipal();
         principal.parseXML(document.getDocumentElement());
         return principal;
      }
      catch(Exception e) {
         LOG.error("Failed to load value", e);
      }

      return null;
   }

   static <T> T loadJson(Class<T> clazz, String json, ObjectMapper mapper) {
      try {
         return mapper.readValue(json, clazz);
      }
      catch(Exception e) {
         LOG.error("Failed to load value", e);
         return null;
      }
   }

   /**
    * Serializes the prop map with embedded type information for polymorphic values.
    */
   private String savePropMap(Map<String, Object> propMap, ObjectMapper mapper) {
      if(propMap == null || propMap.isEmpty()) {
         return null;
      }

      try {
         return mapper.writeValueAsString(new TypedPropertyMapWrapper(propMap));
      }
      catch(Exception e) {
         LOG.error("Failed to save prop map ({} entries, keys: {}): {}",
                   propMap.size(), propMap.keySet(), e, e);
         return null;
      }
   }

   /**
    * Deserializes the prop map, restoring type information for polymorphic values.
    */
   private Map<String, Object> loadPropMap(String json, ObjectMapper mapper) {
      Map<String, Object> result = new ConcurrentHashMap<>();

      if(json == null || json.isEmpty()) {
         return result;
      }

      try {
         TypedPropertyMapWrapper wrapper = mapper.readValue(json, TypedPropertyMapWrapper.class);
         Map<String, Object> values = wrapper.getValues();

         if(values != null) {
            // a concurrent map holds no null keys or values, and a null value means "not set"
            values.forEach((key, value) -> {
               if(key != null && value != null) {
                  result.put(key, value);
               }
            });
         }
      }
      catch(Exception e) {
         LOG.error("Failed to load prop map (json length: {}): {}",
                   json.length(), e, e);
      }

      return result;
   }

   /**
    * Encode the undo/redo checkpoint points as VCDIFF binary deltas.
    * Checkpoints are stored as deltas in reverse order (newest first), using the sheet XML as the base.
    * Since the sheet contains the latest state, the newest checkpoint (end of list) will have
    * the smallest delta from the sheet.
    */
   static void encodePointDeltas(RuntimeSheetState state, String sheetXml) {
      List<String> points = state.getPoints();

      if(points == null || points.isEmpty() || sheetXml == null) {
         return;
      }

      List<byte[]> deltas = new ArrayList<>();

      // Points alternates: [className, xml, className, xml, ...]
      // Newest checkpoint is at the end, which is closest to the sheet.
      // Store deltas in reverse order: sheet -> newest -> ... -> oldest
      byte[] previousBytes = sheetXml.getBytes(StandardCharsets.UTF_8);

      for(int i = points.size() - 2; i >= 0; i -= 2) {
         String xml = points.get(i + 1);
         byte[] currentBytes = xml.getBytes(StandardCharsets.UTF_8);

         try {
            byte[] delta = createVcdiffDelta(previousBytes, currentBytes);
            deltas.add(delta);
            previousBytes = currentBytes;
         }
         catch(IOException e) {
            LOG.error("Failed to create VCDIFF delta for checkpoint, skipping", e);
         }
      }

      state.setPointDeltas(deltas);
      state.setPoints(null);  // Clear original points, now stored as deltas
   }

   /**
    * Decode point deltas and populate the points list.
    * Deltas are stored in reverse order (newest first), so we reconstruct from sheet -> newest -> oldest,
    * then reverse to restore original order (oldest first).
    * Each sheet is created immediately after decoding to minimize memory usage.
    *
    * @param deltas the delta-encoded checkpoint data
    * @param sheetXml the base sheet XML to decode from
    * @param sheetFactory function to create a sheet from XML
    */
   <T extends AbstractSheet> void decodePointDeltas(
      List<byte[]> deltas, String sheetXml, Function<String, T> sheetFactory)
   {
      if(deltas == null || deltas.isEmpty() || sheetXml == null) {
         if(points == null) {
            points = new XSwappableSheetList(contextPrincipal);
         }

         return;
      }

      List<T> sheets = new ArrayList<>();
      byte[] previousBytes = sheetXml.getBytes(StandardCharsets.UTF_8);

      for(int i = 0; i < deltas.size(); i++) {
         byte[] delta = deltas.get(i);
         byte[] currentBytes;

         try {
            currentBytes = applyVcdiffDelta(previousBytes, delta);
         }
         catch(IOException e) {
            LOG.error("Failed to apply VCDIFF delta for checkpoint at index {}", i, e);
            continue;
         }

         String xml = new String(currentBytes, StandardCharsets.UTF_8);
         previousBytes = currentBytes;

         // Create sheet immediately so XML can be garbage collected
         T sheet = sheetFactory.apply(xml);

         if(sheet != null) {
            sheets.add(sheet);
         }
      }

      // Reverse to restore original order (oldest first)
      Collections.reverse(sheets);

      points = new XSwappableSheetList(contextPrincipal);

      for(T sheet : sheets) {
         points.add(sheet);
      }
   }

   /**
    * Create a VCDIFF binary delta between source and target.
    */
   static byte[] createVcdiffDelta(byte[] source, byte[] target) throws IOException {
      ByteArrayOutputStream deltaOut = new ByteArrayOutputStream();
      VCDiffEncoder<OutputStream> encoder = VCDiffEncoderBuilder.builder()
         .withDictionary(source)
         .buildSimple();
      encoder.encode(target, deltaOut);
      return deltaOut.toByteArray();
   }

   /**
    * Apply a VCDIFF binary delta to source to reconstruct target.
    */
   static byte[] applyVcdiffDelta(byte[] source, byte[] delta) throws IOException {
      ByteArrayOutputStream targetOut = new ByteArrayOutputStream();
      VCDiffDecoder decoder = VCDiffDecoderBuilder.builder().buildSimple();
      decoder.decode(source, delta, targetOut);
      return targetOut.toByteArray();
   }

   /**
    * A checkpoint list and the current point in it.
    */
   record CheckpointState(XSwappableSheetList points, int point) {
   }

   static final class XSwappableSheetList {
      public XSwappableSheetList(XPrincipal contextPrincipal) {
         this.values = new LinkedList<>();
         this.contextPrincipal = contextPrincipal;
      }

      public int size() {
         return values.size();
      }

      public void dispose() {
         disposed = true;
         clear();
      }

      public AbstractSheet get(int index) {
         AbstractSheet sheet;
         XSwappableSheet swappable = values.get(index);

         if(!disposed) {
            swappable.waitForSwapIn();
         }

         synchronized(swappable) {
            if(!disposed) {
               swappable.access();
            }

            sheet = swappable.get();
         }

         return sheet;
      }

      public void add(AbstractSheet element) {
         add(size(), element);
      }

      public void add(int index, AbstractSheet element) {
         if(index > values.size() || index < 0) {
            throw new IndexOutOfBoundsException(
               "Index: " + index + ", Size: " + values.size());
         }

         // shouldn't need to wait for memory since adding to values only
         // adds one item to the list and doesn't release increase the
         // amount of memory by much. allow it to proceed actually makes
         // the new sheet swappable immediately to free up memory faster.
         //XSwapper.getSwapper().waitForMemory();

         XSwappableSheet swappable = new XSwappableSheet(element, this.contextPrincipal);
         swappable.complete();
         values.add(index, swappable);
      }

      public void set(int index, AbstractSheet element) {
         remove(index);
         add(index, element);
      }

      public void remove(int index) {
         XSwappableSheet swappable = values.remove(index);
         swappable.dispose();
      }

      public void clear() {
         while(size() > 0) {
            remove(0);
         }
      }

      // Returns {className, xml} for saveState without calling access() or validate().
      // Avoids the swap-in round-trip (decompress + DOM parse + object + reserialize)
      // for checkpoints that are already on disk.
      String[] getXmlForState(int index) {
         XSwappableSheet swappable = values.get(index);

         synchronized(swappable) {
            String className = swappable.sheetClassName;
            String xml = swappable.getXml();

            if(className == null || xml == null) {
               return null;
            }

            return new String[]{ className, xml };
         }
      }

      @SuppressWarnings("removal")
      @Override
      protected void finalize() throws Throwable {
         dispose();
         super.finalize();
      }

      private final List<XSwappableSheet> values;
      private final XPrincipal contextPrincipal;
      private boolean disposed;
   }

   public static final class XSwappableSheet extends XSwappable {
      public XSwappableSheet(AbstractSheet sheet, XPrincipal contextPrincipal) {
         this.sheet = sheet;
         this.sheetClassName = sheet != null ? sheet.getClass().getName() : null;
         this.contextPrincipal = contextPrincipal;
         this.contextOrgId = OrganizationContextHolder.getCurrentOrgId();
         this.valid = true;
         this.monitor = XSwapper.getSwapper().getMonitor();

         if(monitor != null) {
            isCountHM = monitor.isLevelQualified(XSwappableMonitor.HITS);
            isCountRW = monitor.isLevelQualified(XSwappableMonitor.READ);
         }
      }

      public void access() {
         if(isCountHM) {
            if(valid && !lastValid) {
               monitor.countHits(XSwappableMonitor.SHEET, 1);
               lastValid = true;
            }
            else if(!valid) {
               monitor.countMisses(XSwappableMonitor.SHEET, 1);
               lastValid = false;
            }
         }

         if(!valid) {
            DEBUG_LOG.debug("Validate swapped data: {}", this);
            validate(false);
         }
      }

      /**
       * Wait for memory before the swapped sheet is read back, outside of the lock.
       */
      void waitForSwapIn() {
         if(!valid) {
            getSwapper().waitForMemory();
         }
      }

      @Override
      public double getSwapPriority() {
         if(disposed || !completed || !valid || !isSwappable()) {
            return 0;
         }

         // sheet on the swappable sheet list is only used in undo/redo/rollback
         // it can be swapped immediately to conserve memory
         return 100;
      }

      @Override
      public void complete() {
         if(disposed || completed) {
            return;
         }

         completed = true;
         super.complete();
      }

      @Override
      public boolean isCompleted() {
         return completed;
      }

      @Override
      public boolean isSwappable() {
         return !disposed;
      }

      private void validate(boolean reset) {
         valid = true;
         File file = getFile(prefix + ".tdat");

         if(!file.exists()) {
            LOG.warn("Swap file for sheet is missing, the sheet is no longer available: {}", file);
            return;
         }

         InputStream input = null;

         try {
            input = Tool.createUncompressInputStream(new FileInputStream(file));
            Document document = Tool.parseXML(input);

            if(isCountRW) {
               monitor.countRead(file.length(), XSwappableMonitor.SHEET);
            }

            Element element = document.getDocumentElement();
            Class<?> clazz = Class.forName(Tool.getAttribute(element, "class"));
            AbstractSheet sheet = (AbstractSheet) clazz.getConstructor().newInstance();
            sheet.parseXML(element);
            this.sheet = sheet;
         }
         catch(Exception exc) {
            LOG.error("Failed to load swapped viewsheet", exc);
         }
         finally {
            IOUtils.closeQuietly(input);
         }

         if(reset) {
            file.delete();
         }
      }

      @Override
      public boolean isValid() {
         return valid;
      }

      @Override
      public synchronized boolean swap() {
         XPrincipal oldContextPrincipal = (XPrincipal) ThreadContext.getContextPrincipal();
         String oldOrgId = OrganizationContextHolder.getCurrentOrgId();
         ThreadContext.setContextPrincipal(this.contextPrincipal);

         if(this.contextOrgId != null) {
            OrganizationContextHolder.setCurrentOrgId(this.contextOrgId);
         }

         try {

            if(getSwapPriority() == 0) {
               return false;
            }

            valid = false;
            boolean swapped = false;

            try {
               swapped = _swap();
            }
            finally {
               // the write failed (or threw), the sheet is still in memory, keep using it
               if(!swapped) {
                  valid = true;
               }
            }

            return swapped;
         }
         finally {
            ThreadContext.setContextPrincipal(oldContextPrincipal);

            if(oldOrgId != null) {
               OrganizationContextHolder.setCurrentOrgId(oldOrgId);
            }
            else {
               OrganizationContextHolder.clear();
            }
         }
      }

      /**
       * Writes the sheet to its swap file and drops it from memory.
       *
       * @return {@code true} if the sheet was swapped out (or there was nothing to write),
       *         {@code false} if the write failed and the sheet was kept in memory.
       */
      private boolean _swap() {
         // Guard against null sheet before opening the file. This can happen if validate()
         // sets valid=true at the start of loading but the load fails (IOException, OOM,
         // parse error), leaving sheet=null while getSwapPriority() returns 100 — causing
         // XSwapper to call swap() again on a null sheet.
         if(sheet == null) {
            LOG.warn("Skipping swap: sheet is unexpectedly null (disposed={})", disposed);
            return true;
         }

         if(disposed) {
            return true;
         }

         File file = getFile(prefix + ".tdat");

         // reuse the swap file only if this swappable wrote it completely, a file that merely
         // exists may be the partial output of a failed write
         if(fileWritten) {
            sheet = null;
            return true;
         }

         FileOutputStream fileOutput = null;
         boolean written = false;

         try {
            fileOutput = new FileOutputStream(file);
            OutputStream output = Tool.createCompressOutputStream(fileOutput);
            PrintWriter writer = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
            writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
            Worksheet.setIsTEMP(true);
            sheet.writeXML(writer);
            writer.close();

            // PrintWriter swallows IOExceptions (e.g. disk full) and only sets an error flag
            if(writer.checkError()) {
               throw new IOException("Failed to write swap file: " + file);
            }

            written = true;
         }
         catch(Exception exc) {
            LOG.warn("Failed to write swapped sheet, keeping it in memory: {}", exc.toString());
            LOG.debug("Failed to write swapped sheet", exc);
         }
         finally {
            Worksheet.setIsTEMP(false);
            // close the file even if closing the writer chain failed part way, an open handle
            // would keep the partial file from being deleted on Windows
            IOUtils.closeQuietly(fileOutput);

            if(!written) {
               fileWritten = false;

               if(file.exists() && !file.delete()) {
                  LOG.debug("Failed to delete partial swap file: {}", file);
               }
            }
         }

         if(!written) {
            return false;
         }

         fileWritten = true;
         sheet = null;

         if(isCountRW) {
            monitor.countWrite(file.length(), XSwappableMonitor.SHEET);
         }

         return true;
      }

      @Override
      public File[] getSwapFiles() {
         File file = getFile(prefix + ".tdat");
         return new File[]{ file };
      }

      @Override
      public synchronized void dispose() {
         if(disposed) {
            return;
         }

         disposed = true;
         sheet = null;
         File file = getFile(prefix + ".tdat");

         if(file.exists() && !file.delete()) {
            FileSystemService.getInstance().remove(file, 30000);
         }
      }

      public AbstractSheet get() {
         return sheet;
      }

      // Returns the sheet's XML for saveState serialization without triggering validate().
      // If the sheet is in memory, serializes to XML directly.
      // If the sheet is swapped and is a Worksheet, falls back to validate() + writeXML() to
      // produce non-ISTEMP XML — _swap() writes the .tdat with Worksheet.setIsTEMP(true), and
      // storing that raw XML in Ignite causes SnapshotEmbeddedTableAssembly to reference temp
      // paths local to this node when another node restores an undo checkpoint.
      // For other sheet types (Viewsheet etc.), reads the .tdat file directly, skipping the
      // DOM parse + object construction + re-serialize round-trip. The ISTEMP flag set by
      // _swap() is a ThreadLocal read exclusively by SnapshotEmbeddedTableAssembly, which is
      // a Worksheet-only class — Viewsheet.writeXML() never consults it, so raw .tdat bytes
      // for non-Worksheet checkpoints are safe to store in Ignite without re-serialization.
      String getXml() {
         if(valid) {
            if(sheet == null) {
               return null;
            }

            StringWriter buffer = new StringWriter();
            PrintWriter writer = new PrintWriter(buffer);
            sheet.writeXML(writer);
            writer.flush();
            return buffer.toString();
         }

         // Worksheet checkpoints are written with Worksheet.setIsTEMP(true) by _swap().
         // Fall back to validate() + writeXML() so Ignite receives non-ISTEMP XML.
         if(Worksheet.class.getName().equals(sheetClassName)) {
            validate(false);

            if(sheet == null) {
               return null;
            }

            StringWriter buffer = new StringWriter();
            PrintWriter writer = new PrintWriter(buffer);
            sheet.writeXML(writer);
            writer.flush();
            return buffer.toString();
         }

         File file = getFile(prefix + ".tdat");

         if(!file.exists()) {
            LOG.warn("Swap file missing for checkpoint serialization: {}", file);
            return null;
         }

         try(InputStream in = Tool.createUncompressInputStream(new FileInputStream(file))) {
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            // Strip the XML declaration written by _swap() — saveState stores element XML only.
            return xml.replaceFirst("^<\\?xml[^?]*\\?>\\s*", "");
         }
         catch(Exception e) {
            LOG.error("Failed to read swapped sheet XML for state serialization", e);
            return null;
         }
      }

      private AbstractSheet sheet;
      private final String sheetClassName;
      private final XPrincipal contextPrincipal;
      private final String contextOrgId;
      private boolean valid;
      private boolean lastValid = false;
      private boolean completed = false;
      private boolean disposed = false;
      // true when the swap file holds a complete copy of the sheet written by _swap()
      private boolean fileWritten = false;
      private final transient XSwappableMonitor monitor;
      private transient boolean isCountHM = false;
      private transient boolean isCountRW = false;
   }

   protected AssetEntry entry;      // asset entry
   protected long accessed;         // last accessed time
   protected Principal user;        // user who opened it
   protected XPrincipal contextPrincipal;
   protected boolean editable;      // editable flag
   protected volatile XSwappableSheetList points; // total points
   protected volatile int point;    // current point
   protected int max;               // max undoes
   protected int savePoint;         // save point
   private String eid;              // container runtime sheet id
   private String id;               // runtime sheet id
   private String socketSessionId;  // web socket session id
   private String socketUserName;   // web socket user name
   private String lowner;           // user who locked it
   private boolean isLockProcessed; // unlocked flag
   private boolean disposed;        // disposed flag
   volatile long heartbeat = System.currentTimeMillis(); // heartbeat timestamp
   // read and written by concurrent requests of the sheet (e.g. __EXPORTING__ by an export and
   // export/check), without the sheet monitor (77227)
   private Map<String, Object> prop = new ConcurrentHashMap<>();
   private String previousURL;

   // Guards the pair of points and point of all sheets. It is only held to read or assign those
   // fields, never while taking another lock.
   private static final Object CHECKPOINT_LOCK = new Object();

   // the viewsheet.heartbeat.timeout value most recently complained about, per organization,
   // since the property itself is organization-scoped; see warnHeartbeatTimeout
   private static final Map<String, String> lastWarnedHeartbeatTimeout = new ConcurrentHashMap<>();

   private static final Logger LOG =
      LoggerFactory.getLogger(RuntimeSheet.class);
   private static final Logger DEBUG_LOG =
      LoggerFactory.getLogger("inetsoft.swap_data");
}
