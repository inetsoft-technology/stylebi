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
package inetsoft.web.composer;

import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.service.XEngine;
import inetsoft.uql.XNode;
import inetsoft.util.*;
import inetsoft.web.composer.model.*;
import inetsoft.web.composer.model.WorksheetSearchResult.Ancestor;
import inetsoft.web.composer.model.WorksheetSearchResult.Hit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;

/**
 * Bug #86431: finds the items below a level of the worksheet Insert tab. The containers are listed
 * through {@link AssetTreeService#getNodes}, so the permissions and worksheet rules are those of
 * the level listings. Table names come from the held meta data, and a database is only connected to
 * when the request asks for its tables.
 */
@Service
public class WorksheetSearchService {
   public WorksheetSearchService(AssetTreeService assetTreeService,
                                 AssetRepository assetRepository, XRepository xRepository)
   {
      this.assetTreeService = assetTreeService;
      this.assetRepository = assetRepository;
      this.xRepository = xRepository;
   }

   public WorksheetSearchResult search(WorksheetSearchRequest request, Principal principal)
      throws Exception
   {
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeLimit);
      Search search = new Search(request, principal);
      search.level();

      for(Database database : search.databases) {
         search.held(database);
      }

      if(request.tables()) {
         search.load(deadline);
      }

      return search.result();
   }

   /** The order of two names, case-insensitive, with a space or a punctuation before a letter. */
   static int compareNames(Collator collator, String name1, String name2) {
      int i = 0;
      int j = 0;

      while(i < name1.length() && j < name2.length()) {
         int end1 = runEnd(name1, i);
         int end2 = runEnd(name2, j);
         boolean word1 = Character.isLetterOrDigit(name1.charAt(i));
         boolean word2 = Character.isLetterOrDigit(name2.charAt(j));
         int result;

         if(word1 && word2) {
            result = collator.compare(name1.substring(i, end1), name2.substring(j, end2));
         }
         else if(word1 || word2) {
            result = word1 ? 1 : -1;
         }
         else {
            result = Character.compare(name1.charAt(i), name2.charAt(j));
         }

         if(result != 0) {
            return result;
         }

         i = end1;
         j = end2;
      }

      return Boolean.compare(i < name1.length(), j < name2.length());
   }

   // a run of letters and digits, or one other character
   private static int runEnd(String name, int start) {
      int end = start + 1;

      if(Character.isLetterOrDigit(name.charAt(start))) {
         while(end < name.length() && Character.isLetterOrDigit(name.charAt(end))) {
            end++;
         }
      }

      return end;
   }

   private static String key(AssetEntry entry) {
      String source = entry.getProperty("prefix");
      return entry.toIdentifier() + "\n" + (source == null ? "" : source);
   }

   private static String label(TreeNodeModel node) {
      return node.alias() == null || node.alias().isEmpty() ? node.label() : node.alias();
   }

   private record Database(AssetEntry entry, List<Ancestor> ancestors) {
   }

   private record Found(Hit hit, String name, String location) {
   }

   /** One running table search of one database. */
   private static final class Task {
      final List<Found> found = Collections.synchronizedList(new ArrayList<>());
      final CountDownLatch done = new CountDownLatch(1);
      volatile boolean failed;
      volatile boolean incomplete;
      volatile boolean busy;
      volatile long started;
      Database database;
   }

   /** The state of one request. */
   private final class Search {
      Search(WorksheetSearchRequest request, Principal principal) {
         this.request = request;
         this.principal = principal;
         locale = principal instanceof SRPrincipal user && user.getLocale() != null ?
            user.getLocale() : ThreadContext.getLocale();
         query = request.query() == null ? "" : request.query().trim().toLowerCase(locale);
         collator = Collator.getInstance(locale);
         collator.setStrength(Collator.SECONDARY);
         catalog = Catalog.getCatalog(principal);
      }

      /** Walks the containers of the open level. */
      void level() throws Exception {
         AssetEntry level = request.entry();

         if(level == null) {
            for(TreeNodeModel root : list(null).treeNodeModel().children()) {
               AssetEntry entry = (AssetEntry) root.data();

               // the rows of the data source root and the worksheet root are the top level
               if(entry.getType() == AssetEntry.Type.DATA_SOURCE_FOLDER) {
                  children(entry, List.of());
               }
               // the worksheet root is a row of the top level, named as the list names it
               else if(entry.getType() == AssetEntry.Type.FOLDER) {
                  visit(TreeNodeModel.builder().from(root)
                           .label(catalog.getString("composer.ws.insert.worksheets"))
                           .alias(null)
                           .build(), List.of());
               }
            }
         }
         // The open level is the client's entry: its scope, path and properties are not trusted,
         // and it is never listed or walked itself. Only what identifies it is read, into an
         // entry built here, which the listing then checks.
         else if(level.isDataModelFolder()) {
            if(request.parent() == null) {
               return;
            }

            AssetEntry source = dataSource(request.parent().getProperty("prefix"));
            LoadAssetTreeNodesValidator listing = list(source);

            if(!needsSignIn(listing, source.getName())) {
               for(TreeNodeModel node : listing.treeNodeModel().children()) {
                  AssetEntry folder = (AssetEntry) node.data();

                  if(folder.isDataModelFolder() && folder.getPath().equals(level.getPath())) {
                     for(TreeNodeModel child : node.children()) {
                        visit(child, List.of());
                     }
                  }
               }
            }
         }
         else if(level.isPhysicalFolder()) {
            // the tables come from the meta data, which the engine reads with PHYSICAL_TABLE only
            AssetEntry source = dataSource(level.getProperty("prefix"));

            if(!needsSignIn(list(source), source.getName())) {
               physicalLevel = level.getPath();
               databases.add(new Database(source, List.of()));
            }
         }
         else if(level.isDataSource()) {
            AssetEntry source = dataSource(level.getProperty("prefix"));
            LoadAssetTreeNodesValidator listing = list(source);

            if(!needsSignIn(listing, source.getName())) {
               databases.add(new Database(source, List.of()));

               for(TreeNodeModel child : listing.treeNodeModel().children()) {
                  visit(child, List.of());
               }
            }
         }
         else if(level.isDataSourceFolder()) {
            children(dataSourceFolder(level.getPath()), List.of());
         }
         else if(level.getType() == AssetEntry.Type.FOLDER) {
            children(worksheetFolder(level), List.of());
         }
         // any other level has nothing below it
      }

      private AssetEntry dataSource(String name) {
         return queryEntry(AssetEntry.Type.DATA_SOURCE, name);
      }

      private AssetEntry dataSourceFolder(String path) {
         return queryEntry(AssetEntry.Type.DATA_SOURCE_FOLDER, path);
      }

      // the root is refused: the listing checks no permission on a root entry
      private AssetEntry queryEntry(AssetEntry.Type type, String path) {
         if(Tool.isEmptyString(path) || "/".equals(path)) {
            throw new java.lang.SecurityException("Invalid data source: " + path);
         }

         AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, type, path, null);
         entry.setProperty("prefix", path);
         return entry;
      }

      // the listing of a worksheet folder checks each item in it
      private AssetEntry worksheetFolder(AssetEntry level) {
         int scope = level.getScope();

         if(scope != AssetRepository.GLOBAL_SCOPE && scope != AssetRepository.USER_SCOPE) {
            throw new java.lang.SecurityException("Invalid folder: " + level.getPath());
         }

         return new AssetEntry(scope, AssetEntry.Type.FOLDER, level.getPath(), level.getUser());
      }

      private void children(AssetEntry entry, List<Ancestor> ancestors) throws Exception {
         for(TreeNodeModel child : list(entry).treeNodeModel().children()) {
            visit(child, ancestors);
         }
      }

      /** An item of a listing; it is a hit only below the open level. */
      private void visit(TreeNodeModel node, List<Ancestor> ancestors) throws Exception {
         AssetEntry entry = (AssetEntry) node.data();

         if(!listed(entry)) {
            return;
         }

         String label = label(node);

         if(!ancestors.isEmpty() && !request.tables() && matches(label)) {
            add(found, TreeNodeModel.builder().from(node).children(List.of()).build(), label,
                ancestors);
         }

         List<Ancestor> path = new ArrayList<>(ancestors);
         path.add(new Ancestor(entry, label));

         try {
            if(entry.isDataSource()) {
               LoadAssetTreeNodesValidator listing = list(entry);

               if(!needsSignIn(listing, label)) {
                  databases.add(new Database(entry, path));

                  for(TreeNodeModel child : listing.treeNodeModel().children()) {
                     visit(child, path);
                  }
               }
            }
            else if(entry.isDataModelFolder()) {
               for(TreeNodeModel child : node.children()) {
                  visit(child, path);
               }
            }
            // by exact type: isFolder() is also true of an entity, which has only columns
            else if(entry.isDataSourceFolder() || entry.getType() == AssetEntry.Type.FOLDER ||
               entry.isLogicModel() && !request.tables())
            {
               children(entry, path);
            }
         }
         catch(Exception e) {
            // one broken container must not fail the search of the others
            LOG.warn("Failed to search {}", entry, e);
         }
      }

      // the rows that the Insert tab's list shows (ws-insert-list.ts)
      private boolean listed(AssetEntry entry) {
         return switch(entry.getType()) {
            case DATA_SOURCE ->
               "jdbc".equals(entry.getProperty(AssetEntry.DATA_SOURCE_TYPE));
            case WORKSHEET -> !entry.toIdentifier().equals(request.worksheetId());
            case FOLDER -> !"cubeRoot".equals(entry.getProperty("entryName"));
            case DATA_SOURCE_FOLDER, LOGIC_MODEL, DATA_MODEL_FOLDER, TABLE -> true;
            default -> false;
         };
      }

      private boolean needsSignIn(LoadAssetTreeNodesValidator listing, String name) {
         boolean needed = listing.parameters() != null && !listing.parameters().isEmpty();

         if(needed) {
            signIn.add(name);
         }

         return needed;
      }

      private LoadAssetTreeNodesValidator list(AssetEntry entry) throws Exception {
         LoadAssetTreeNodesEvent event = LoadAssetTreeNodesEvent.builder()
            .targetEntry(entry)
            .publish(true)
            .build();
         // the flags of the level listings, except that it never connects (physical=false)
         return assetTreeService.getNodes(true, false, true, false, false, false, false, true,
                                          false, false, false, event, principal);
      }

      private boolean matches(String label) {
         return label != null && label.toLowerCase(locale).contains(query);
      }

      private void add(List<Found> list, TreeNodeModel node, String label,
                       List<Ancestor> ancestors)
      {
         StringJoiner location = new StringJoiner("\n");
         ancestors.forEach(ancestor -> location.add(ancestor.label()));
         list.add(new Found(new Hit(node, List.copyOf(ancestors)), label, location.toString()));
      }

      /** The folders and tables of a database that the held meta data has. */
      void held(Database database) throws Exception {
         List<Found> list = new ArrayList<>();
         boolean complete = walk(database, true, list,
                                 (session, xds, mtype) -> xRepository.getHeldMetaData(xds, mtype));

         if(!complete) {
            tablesMissing = true;
         }

         // the names of a database that is about to be loaded are all returned by its task
         if(complete || !request.tables()) {
            found.addAll(list);
         }
         else {
            missing.add(database);
         }
      }

      private boolean walk(Database database, boolean held, List<Found> list,
                           AbstractAssetEngine.PhysicalMetaData metaData) throws Exception
      {
         if(!(assetRepository instanceof AbstractAssetEngine engine)) {
            return true;
         }

         try {
            return engine.walkPhysicalEntries(
               database.entry(), principal, held, metaData, (entry, folders) -> {
                  addPhysical(database, entry, folders, list);
               });
         }
         catch(Exception e) {
            LOG.warn("Failed to search the tables of {}", database.entry(), e);
            return false;
         }
      }

      private void addPhysical(Database database, AssetEntry entry, List<AssetEntry> folders,
                               List<Found> list)
      {
         // the Tables, Views and Synonyms folders group the rows, they are not results
         if(folders.isEmpty() || request.tables() && !entry.isPhysicalTable()) {
            return;
         }

         List<Ancestor> ancestors = new ArrayList<>(database.ancestors());
         int from = 0;

         if(physicalLevel != null) {
            if(!entry.getPath().startsWith(physicalLevel + "/")) {
               return;
            }

            while(from < folders.size() && !folders.get(from).getPath().equals(physicalLevel)) {
               from++;
            }

            from++;
         }

         for(int i = from; i < folders.size(); i++) {
            AssetEntry folder = folders.get(i);
            ancestors.add(new Ancestor(folder, AssetUtil.getEntryLabel(folder, catalog)));
         }

         String label = AssetUtil.getEntryLabel(entry, catalog);

         // a direct child of the open level is one of its rows
         if(!ancestors.isEmpty() && matches(label)) {
            add(list, node(entry, label), label, ancestors);
         }
      }

      private TreeNodeModel node(AssetEntry entry, String label) {
         // as the level listing sets it; tables are only read with PHYSICAL_TABLE access
         entry.setProperty("sqlEnabled", "true");
         return TreeNodeModel.builder()
            .label(label)
            .data(entry)
            .dataLabel(entry.toIdentifier())
            .dragName(entry.getType().name().toLowerCase())
            .leaf(entry.isPhysicalTable())
            .tooltip(entry.getProperty("Tooltip"))
            .build();
      }

      /** Connects to the databases whose table names are missing, within the time limit. */
      void load(long deadline) throws InterruptedException {
         List<Task> tasks = new ArrayList<>();
         String org = OrganizationManager.getInstance().getCurrentOrgID(principal);

         for(Database database : missing) {
            String key = org + "\n" + database.entry().getProperty("prefix");
            Task task = new Task();
            task.database = database;

            tasks.add(task);
            start(key, task, deadline);
         }

         for(Task task : tasks) {
            // not interrupted if late: the failure would be cached for the source
            if(!task.done.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
               timedOut = true;
            }

            if(task.busy) {
               timedOut = true;
            }

            found.addAll(task.found);

            if(task.failed) {
               notConnected.add(task.database.entry().getName());
            }
         }
      }

      private void start(String key, Task task, long deadline) {
         GroupedThread thread = new GroupedThread(principal) {
            @Override
            protected void doRun() {
               try {
                  ThreadContext.setContextPrincipal(principal);

                  if(!claim(key, task, deadline)) {
                     task.busy = true;
                     return;
                  }

                  boolean complete = walk(
                     task.database, false, task.found, (session, xds, mtype) -> {
                        XNode node = xRepository.getMetaData(session, xds, mtype, true, null);

                        if(XEngine.isMetaDataFailure(node)) {
                           task.failed = true;
                           return null;
                        }

                        return node;
                     });
                  task.failed |= !complete;
               }
               catch(Exception e) {
                  LOG.warn("Failed to load the tables of {}", key, e);
                  task.failed = true;
               }
               finally {
                  running.remove(key, task);
                  task.done.countDown();
               }
            }
         };
         thread.setDaemon(true);
         thread.start();
      }

      WorksheetSearchResult result() {
         Set<String> keys = new HashSet<>(
            request.shown() == null ? List.of() : request.shown());
         int limit = MAX_HITS - (request.tables() ? keys.size() : 0);
         List<Found> sorted = new ArrayList<>();

         for(Found item : found) {
            // the keys tell hits apart, and drop those already shown
            if(keys.add(key((AssetEntry) item.hit().node().data()))) {
               sorted.add(item);
            }
         }

         Comparator<Found> byStart = Comparator.comparing(
            item -> !item.name().toLowerCase(locale).startsWith(query));
         sorted.sort(byStart
            .thenComparing((a, b) -> compareNames(collator, a.name(), b.name()))
            .thenComparing((a, b) -> compareNames(collator, a.location(), b.location())));
         boolean more = sorted.size() > Math.max(limit, 0);

         return new WorksheetSearchResult(
            sorted.stream().limit(Math.max(limit, 0)).map(Found::hit).toList(), more,
            !request.tables() && tablesMissing, List.copyOf(signIn), List.copyOf(notConnected),
            timedOut);
      }

      private final WorksheetSearchRequest request;
      private final Principal principal;
      private final Locale locale;
      private final String query;
      private final Collator collator;
      private final Catalog catalog;
      private final List<Found> found = new ArrayList<>();
      private final List<Database> databases = new ArrayList<>();
      private final List<Database> missing = new ArrayList<>();
      private final Set<String> signIn = new LinkedHashSet<>();
      private final Set<String> notConnected = new LinkedHashSet<>();
      private String physicalLevel;
      private boolean tablesMissing;
      private boolean timedOut;
   }

   /**
    * Makes a task the only one loading its database. Another search's task is waited for, and its
    * names are then read by this one; what it found was filtered for its own user and query.
    *
    * @return false if the other task did not end in time.
    */
   private boolean claim(String key, Task task, long deadline) throws InterruptedException {
      while(true) {
         task.started = System.nanoTime();
         Task other = running.putIfAbsent(key, task);

         if(other == null) {
            return true;
         }

         // one that has already outlasted a whole request is not waited for
         if(System.nanoTime() - other.started > TimeUnit.MILLISECONDS.toNanos(timeLimit) ||
            !other.done.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS))
         {
            return false;
         }
      }
   }

   // package private for the tests
   long timeLimit = 9500;

   private final AssetTreeService assetTreeService;
   private final AssetRepository assetRepository;
   private final XRepository xRepository;
   private final Map<String, Task> running = new ConcurrentHashMap<>();

   private static final int MAX_HITS = 100;
   private static final Logger LOG = LoggerFactory.getLogger(WorksheetSearchService.class);
}
