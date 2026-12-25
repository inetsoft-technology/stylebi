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

package inetsoft.web.wiz.controller;

import inetsoft.web.wiz.WizUtil;
import inetsoft.report.internal.Util;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.DataSourceFolder;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.DependencyException;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.jdbc.SQLHelper;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.tabular.ScriptedQuery;
import inetsoft.uql.tabular.SelectableTabularQuery;
import inetsoft.uql.tabular.TabularCatalogProvider;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.uql.util.Config;
import inetsoft.util.MessageException;
import inetsoft.util.audit.ActionRecord;
import inetsoft.web.admin.content.database.*;
import inetsoft.web.admin.content.database.types.*;
import inetsoft.web.admin.content.repository.DataSourceSettingsModel;
import inetsoft.web.admin.content.repository.DatabaseDatasourcesService;
import inetsoft.web.admin.content.repository.FolderDeleteResult;
import inetsoft.web.admin.content.repository.ResourcePermissionService;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.security.ConnectionStatus;
import inetsoft.web.portal.data.CheckDuplicateResponse;
import inetsoft.web.portal.data.DataSourceBrowserService;
import inetsoft.web.portal.data.DataSourceConnectionStatusRequest;
import inetsoft.web.portal.data.DataSourceInfo;
import inetsoft.web.portal.data.DataSourceStatus;
import inetsoft.web.portal.data.DatasourcesService;
import inetsoft.web.portal.data.ImmutableDataSourceConnectionStatusRequest;
import inetsoft.web.portal.data.MoveCommand;
import inetsoft.web.portal.data.PortalDataType;
import inetsoft.web.portal.service.datasource.DataSourceStatusService;
import inetsoft.web.security.PermissionPath;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import inetsoft.web.wiz.model.*;
import inetsoft.web.wiz.request.*;
import inetsoft.web.wiz.service.EndpointCatalogReader;
import inetsoft.web.wiz.service.UnsupportedDatasourceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.*;

/**
 * Repository browsing and JDBC database editing for the wiz portal's data source management pages.
 *
 * <p>Lives under {@code /api/wiz} rather than proxying the native {@code /api/data/**} endpoints
 * because the two filters that gate those prefixes disagree: {@code CSRFFilter} exempts only
 * {@code /api/wiz/**}, while {@code AbstractSecurityFilter} authenticates a wiz caller by its
 * cookie or its path. Calling a native endpoint with a wiz token therefore succeeds for GET and
 * fails with 403 for every POST — an asymmetry that is very hard to diagnose from the client
 * side.</p>
 *
 * <p>All work is delegated to the portal services, so permission filtering, folder resolution and
 * connection probing behave exactly as they do in the native portal. Only the response shape
 * differs: raw enum names and epoch millis instead of {@code Catalog}-translated labels and
 * server-formatted dates, because the wiz portal does its own i18n.</p>
 *
 * <p>The database editing endpoints likewise delegate to {@code DatabaseDatasourcesService}, the
 * same service the native editor and the EM use, but they absorb three contracts that service
 * inherits from its Angular caller and that no typed client can be expected to honour. The native
 * editor treats the settings model as an opaque envelope it receives and returns untouched; a client
 * that rebuilds the payload from an interface definition would drop exactly the fields that are not
 * in the interface. So: {@code oldName} is filled in here from the request path rather than trusted
 * from the client (without it a save cannot recover the stored password and overwrites it with an
 * empty one), a null password is translated here into the mask constant that triggers that recovery,
 * and {@code permissions} is always left null so a save can never write permissions as a side
 * effect.</p>
 *
 * <p>Authorization is this controller's own responsibility, not the services'. {@code
 * DataSourceBrowserService} filters what it lists by READ, but {@code DatabaseDatasourcesService}
 * and {@code DataSourceStatusService} do not gate their reads at all — the native controllers gate
 * them with {@code @Secured} before delegating, and the equivalent gates are repeated here. Where
 * the rule is conditional and an annotation cannot express it — the connection test, which only
 * needs a permission when it names an existing database — {@code SecurityEngine} is consulted
 * directly. Every denial leaves as a {@code SecurityException}, which
 * {@code WizControllerErrorHandler} turns into a 403; this class must therefore never declare a
 * local {@code @ExceptionHandler}, which would take precedence over that advice.</p>
 */
@RestController
@RequestMapping("/api/wiz")
public class WizDatabaseController {
   public WizDatabaseController(DataSourceBrowserService dataSourceBrowserService,
                                DataSourceStatusService dataSourceStatusService,
                                DatabaseDatasourcesService databaseDatasourcesService,
                                DatabaseTypeService databaseTypeService,
                                SecurityEngine securityEngine,
                                Config uqlConfig,
                                XRepository xrepository,
                                EndpointCatalogReader endpointCatalogReader,
                                DatasourcesService datasourcesService)
   {
      this.dataSourceBrowserService = dataSourceBrowserService;
      this.dataSourceStatusService = dataSourceStatusService;
      this.databaseDatasourcesService = databaseDatasourcesService;
      this.databaseTypeService = databaseTypeService;
      this.securityEngine = securityEngine;
      this.uqlConfig = uqlConfig;
      this.xrepository = xrepository;
      this.endpointCatalogReader = endpointCatalogReader;
      this.datasourcesService = datasourcesService;
      this.mapper = new WizDatabaseMapper(databaseTypeService);
   }

   /**
    * Lists one folder of the data source repository.
    *
    * @param path      the folder to list. Omitted, empty or {@code "/"} lists the root.
    * @param principal the current user; entries they cannot read are omitted by the service.
    *
    * @return the folder contents plus the breadcrumb trail leading to it.
    */
   @GetMapping(value = "/datasources/browser", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDatasourceBrowserModel getDatasourceBrowser(
      @RequestParam(value = "path", required = false) String path,
      Principal principal)
      throws Exception
   {
      String folder = normalizePath(path);

      // root=false always: root=true is the move-dialog mode, which returns the single synthetic
      // root folder entry instead of the folder contents.
      List<DataSourceInfo> infos =
         dataSourceBrowserService.getDataSources(folder, false, null, principal);

      // home=true suppresses the synthetic "/" root crumb, whose label would come pre-translated
      // from the server. The client renders its own root label.
      List<DataSourceInfo> crumbs = dataSourceBrowserService.getBreadcrumbs(folder, true, principal);
      List<String> breadcrumb = new ArrayList<>();

      for(DataSourceInfo crumb : crumbs) {
         if(crumb != null) {
            breadcrumb.add(crumb.path());
         }
      }

      return new WizDatasourceBrowserModel(toEntries(infos), breadcrumb, folder == null);
   }

   /**
    * Searches data source and folder names recursively below a folder.
    *
    * @param request   the search scope and the substring to match.
    * @param principal the current user.
    *
    * @return the matching entries, each carrying its full path, best match first. Empty when no
    *         query was supplied — an empty query would otherwise match the entire repository.
    */
   @PostMapping(value = "/datasources/search", produces = MediaType.APPLICATION_JSON_VALUE)
   public List<WizDatasourceEntry> searchDatasources(
      @RequestBody WizDatasourceSearchRequest request,
      Principal principal)
      throws Exception
   {
      String query = request == null ? null : request.query();

      if(query == null || query.isBlank()) {
         return List.of();
      }

      String folder = normalizePath(request.path());

      return toEntries(dataSourceBrowserService.getSearchDataSources(folder, query, principal));
   }

   /**
    * Reports the recorded connection state of several data sources at once.
    *
    * <p>Does not re-test the connections unless the request asks for it with {@code refresh}: the
    * underlying service would otherwise open a connection to every listed data source and write
    * the outcome back to the repository. Browsing a folder must not have that side effect, so the
    * default reads the stored status only.</p>
    *
    * <p>A {@code refresh} is the Portal's "Refresh Status" and has those side effects, so it is
    * gated like the connection test of a saved data source: WRITE on every listed path (an
    * additional connection {@code P/add} is judged as {@code P::add}, the name its permission is
    * stored under), checked up front so a refresh never quietly degrades to stored state, and at
    * most {@link #MAX_REFRESH_PATHS} paths per call because the service starts one thread and one
    * outbound connection per path.</p>
    *
    * <p>{@code DataSourceStatusService} performs no permission check of its own, so the requested
    * paths are filtered to those the caller can read before it is handed anything. A path the
    * caller cannot read is dropped rather than rejected: the client pairs results with requests by
    * path, so a short answer degrades to "no status known" instead of failing the whole listing,
    * and a probe learns nothing it did not already supply.</p>
    *
    * @param request   the data source paths to report on.
    * @param principal the current user.
    *
    * @return one status per readable requested path, in the order requested.
    */
   @PostMapping(value = "/datasources/statuses", produces = MediaType.APPLICATION_JSON_VALUE)
   public List<WizDatasourceStatus> getDatasourceStatuses(
      @RequestBody WizDatasourceStatusRequest request,
      Principal principal)
      throws Exception
   {
      List<String> requested = request == null ? null : request.paths();

      if(requested == null || requested.isEmpty()) {
         return List.of();
      }

      boolean refresh = request.refresh();
      List<String> paths = new ArrayList<>();

      if(refresh) {
         if(requested.size() > MAX_REFRESH_PATHS) {
            throw new ResponseStatusException(
               HttpStatus.BAD_REQUEST,
               "At most " + MAX_REFRESH_PATHS + " data sources can be re-tested per call");
         }

         for(String path : requested) {
            if(path == null) {
               continue;
            }

            requireDataSourcePermission(
               ResourcePermissionService.getDataSourcePermissionName(path),
               ResourceAction.WRITE, principal);
            paths.add(path);
         }
      }
      else {
         for(String path : requested) {
            if(path != null && WizUtil.checkPermission(securityEngine,
               principal, ResourceType.DATA_SOURCE, path, ResourceAction.READ))
            {
               paths.add(path);
            }
         }
      }

      if(paths.isEmpty()) {
         return List.of();
      }

      DataSourceConnectionStatusRequest statusRequest =
         ImmutableDataSourceConnectionStatusRequest.builder()
            .paths(paths)
            .updateStatus(refresh)
            .timeZone(TimeZone.getDefault().getID())
            .build();

      List<DataSourceStatus> statuses =
         dataSourceStatusService.getDataSourceConnectionStatuses(statusRequest, principal);
      List<WizDatasourceStatus> result = new ArrayList<>();

      // The service answers positionally and drops the path, so re-attach it by input order. A
      // data source that has never been tested yields a null status rather than a missing element.
      for(int i = 0; i < paths.size(); i++) {
         DataSourceStatus status = i < statuses.size() ? statuses.get(i) : null;
         result.add(new WizDatasourceStatus(paths.get(i), status != null && status.connected(),
                                            status == null ? null : status.message()));
      }

      return result;
   }

   /**
    * The endpoint catalogues for a set of data source types.
    *
    * <p>POST rather than GET because the type list is unbounded, matching {@code
    * /datasources/search} and {@code /datasources/statuses} in this same controller.</p>
    *
    * <p>No permission gate: a catalogue is compiled into the connector jar and is identical for
    * every customer, so there is no instance, no path and no stored data to authorize against.</p>
    *
    * <p>{@code unavailable} and {@code unknownType} answer two different questions and must not be
    * merged. Both start from {@code Config.getQueryClass(type)}, a plain map lookup that either
    * returns a class name or {@code null} — {@code null} means the type is not registered in this
    * build at all, permanently, regardless of which plugins get installed, so that case is {@code
    * unknownType} and is never retried. A returned class name is then resolved with {@code
    * Config.getClass}, which does the actual class loading and throws when the type is registered
    * but its connector plugin is not installed; that failure is an environment problem that goes
    * away once the plugin is installed, so it is {@code unavailable}. Collapsing the two would send
    * a client that mistyped a type, or that is talking to a server on a different version, into an
    * endless retry loop against a type that will never resolve, and would point operators at a
    * plugin that does not exist.</p>
    *
    * @param request the types to look up. An absent or empty list yields an empty answer rather
    *                than an error — asking about nothing is not a fault.
    */
   @PostMapping(value = "/datasources/endpoint-catalog", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizEndpointCatalogResponse getEndpointCatalog(@RequestBody WizEndpointCatalogRequest request) {
      Map<String, WizEndpointCatalog> catalogs = new LinkedHashMap<>();
      List<String> notCatalogued = new ArrayList<>();
      List<String> unavailable = new ArrayList<>();
      List<String> unknownType = new ArrayList<>();
      List<String> types = request.getTypes() == null ? List.of() : request.getTypes();
      Set<String> distinctTypes = new LinkedHashSet<>();

      // A null element is neither "no catalogue" nor "unreadable" - it is not a type at all, and
      // uqlConfig.getQueryClass(null) does not reject it, so left unfiltered it would surface as a
      // literal null in the unavailable array with no way for the caller to explain it. A
      // blank string is filtered for the same reason: it cannot name any data source type either.
      for(String type : types) {
         if(type != null && !type.isBlank()) {
            distinctTypes.add(type);
         }
      }

      for(String type : distinctTypes) {
         String className;

         try {
            // A plain map lookup (dxmap.get(type)) that cannot fail for a well-formed registry;
            // caught defensively so a lookup failure is treated the same as the type being absent,
            // rather than being misread as a plugin-load failure below.
            className = uqlConfig.getQueryClass(type);
         }
         catch(Throwable ex) {
            LOG.debug("Failed to resolve the query class name for type {}: {}", type, ex.getMessage());
            className = null;
         }

         if(className == null) {
            // Nothing in the type registry for this string at all. This is permanent - a client
            // typo or a version mismatch, never something a plugin install fixes - so it must not
            // be reported as "unavailable", which the portal retries.
            unknownType.add(type);
            continue;
         }

         Class<?> queryClass;

         try {
            queryClass = uqlConfig.getClass(type, className);
         }
         catch(Throwable ex) {
            // The type is registered, so this is the connector's plugin failing to load - an
            // environment problem, not a verdict about the connector, and not a verdict that the
            // type does not exist. It must not land in notCatalogued or unknownType.
            LOG.debug("Failed to load the query class for type {}: {}", type, ex.getMessage());
            queryClass = null;
         }

         if(queryClass == null) {
            unavailable.add(type);
            continue;
         }

         try {
            WizEndpointCatalog catalog = endpointCatalogReader.readWithConnectorPaging(queryClass);

            if(catalog == null) {
               notCatalogued.add(type);
            }
            else {
               catalogs.put(type, catalog);
            }
         }
         catch(Exception ex) {
            // The resource is there but unreadable. Reporting it as "has no catalogue" would send
            // the portal to ask the user for documentation it does not need.
            LOG.warn("Failed to read the endpoint catalogue for type {}: {}", type, ex.getMessage());
            unavailable.add(type);
         }
      }

      return new WizEndpointCatalogResponse(catalogs, notCatalogued, unavailable, unknownType);
   }

   /**
    * Every connector type that could be ingested, with the size of its catalogue.
    *
    * <p>Exists because the catalogue administration page has to offer a choice before anything has
    * been ingested, and nothing outside StyleBI knows which connector types this build registers.
    * {@code /datasources/endpoint-catalog} answers only for types the caller can already name; this
    * is the enumeration that produces those names.</p>
    *
    * <p>The type strings come from {@code Config.getTabularDataSourceTypes()} and are the same
    * strings {@code XDataSource.getType()} returns, so they join directly against the {@code
    * sourceType} of {@code /datasources/browser}. Non-tabular types are excluded: only a tabular
    * connector can ship an {@code endpoints.json}.</p>
    *
    * <p>No permission gate, for the same reason as {@code /datasources/endpoint-catalog}: this
    * describes the software installed on the server, not any customer's data. It names no instance,
    * no path and no stored value.</p>
    *
    * @return one row per registered tabular type, catalogued or not, sorted by type so the page has
    *         a stable order without doing its own locale-dependent sort.
    */
   @GetMapping(value = "/datasources/endpoint-catalog/types",
               produces = MediaType.APPLICATION_JSON_VALUE)
   public List<WizEndpointCatalogType> getEndpointCatalogTypes() {
      List<String> types;

      try {
         types = uqlConfig.getTabularDataSourceTypes();
      }
      catch(Throwable ex) {
         LOG.warn("Failed to enumerate the tabular data source types: {}", ex.getMessage());
         types = List.of();
      }

      List<WizEndpointCatalogType> result = new ArrayList<>();

      for(String type : types) {
         if(type == null || type.isBlank()) {
            continue;
         }

         result.add(summarizeCatalogue(type));
      }

      result.sort(Comparator.comparing(WizEndpointCatalogType::type));

      return result;
   }

   /**
    * Whether the caller may administer the deployment-wide endpoint catalogue.
    *
    * <p>Lives beside the catalogue endpoints rather than in some general identity API because that
    * is the only question it answers: an ingest writes one catalogue shared by every organization on
    * the deployment, so it is a site-administrator action, not an organization-scoped one.</p>
    *
    * <p>It has to be answered here and cannot be answered by the caller. {@code
    * OrganizationManager.isSiteAdmin} asks the configured security provider whether any of the
    * principal's roles — expanded through inheritance by {@code getAllRoles} — is the system
    * administrator role, and which role that is, is provider configuration. Matching a role name
    * against a token claim would give a different answer on any deployment that renamed the role,
    * and would miss every user holding it by inheritance.</p>
    *
    * <p>The same call is the gate {@code AdminAiController.requireSiteAdmin} uses. As noted there,
    * it answers true for the default principal when security is disabled, so a development install
    * is not locked out and no separate {@code isSecurityEnabled()} branch is needed.</p>
    *
    * @param principal the current user.
    *
    * @return the verdict. Reported rather than enforced: the caller (wiz-services) owns the action
    *         being gated, and a page that can ask beforehand can explain the refusal instead of
    *         showing a bare 403 after the fact.
    */
   @GetMapping(value = "/datasources/endpoint-catalog/admin",
               produces = MediaType.APPLICATION_JSON_VALUE)
   public WizEndpointCatalogAdmin getEndpointCatalogAdmin(Principal principal) {
      return new WizEndpointCatalogAdmin(
         OrganizationManager.getInstance().isSiteAdmin(principal));
   }

   /**
    * One type's catalogue reduced to counts, using the same resolution chain as {@code
    * getEndpointCatalog} so a type cannot be CATALOGUED here and unavailable there.
    *
    * <p>{@code unknownType} has no counterpart: these types come out of the registry itself, so
    * {@code getQueryClass} cannot be absent for one. A null answer would mean the registry changed
    * underneath this loop, which is reported as UNAVAILABLE — retryable — rather than invented into
    * a fourth state.</p>
    */
   private WizEndpointCatalogType summarizeCatalogue(String type) {
      Class<?> queryClass;

      try {
         String className = uqlConfig.getQueryClass(type);
         queryClass = className == null ? null : uqlConfig.getClass(type, className);
      }
      catch(Throwable ex) {
         LOG.debug("Failed to load the query class for type {}: {}", type, ex.getMessage());
         queryClass = null;
      }

      if(queryClass == null) {
         return new WizEndpointCatalogType(type, WizEndpointCatalogType.UNAVAILABLE, 0, 0);
      }

      WizEndpointCatalog catalog;

      try {
         catalog = endpointCatalogReader.read(queryClass);
      }
      catch(Exception ex) {
         LOG.warn("Failed to read the endpoint catalogue for type {}: {}", type, ex.getMessage());
         return new WizEndpointCatalogType(type, WizEndpointCatalogType.UNAVAILABLE, 0, 0);
      }

      if(catalog == null) {
         return new WizEndpointCatalogType(type, WizEndpointCatalogType.NOT_CATALOGUED, 0, 0);
      }

      int described = 0;

      for(WizEndpointCatalogEntry entry : catalog.endpoints()) {
         // Blank counts as absent: a description of whitespace carries no meaning to retrieve by,
         // and reporting it as described would promise the ingest more than it can index.
         if(entry != null && entry.description() != null && !entry.description().isBlank()) {
            described++;
         }
      }

      return new WizEndpointCatalogType(type, WizEndpointCatalogType.CATALOGUED,
                                        catalog.endpoints().size(), described);
   }

   /**
    * Lists the database types the wiz editor can configure, plus the installed driver classes.
    *
    * @return the type dropdown's contents. Types whose driver is not installed are still listed —
    *         the client explains the problem rather than hiding the option.
    */
   @GetMapping(value = "/databases/meta", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDatabaseMeta getDatabaseMeta() {
      DriverAvailability availability = databaseDatasourcesService.getDriverAvailability();
      List<WizDatabaseTypeInfo> types = new ArrayList<>();

      for(DriverAvailability.DriverInfo driver : offeredDrivers(availability)) {
         types.add(new WizDatabaseTypeInfo(driver.getType(), driver.isInstalled(),
                                           driver.getDefaultPort()));
      }

      String[] driverClasses = availability.getDriverClasses();

      return new WizDatabaseMeta(
         types, driverClasses == null ? List.of() : Arrays.asList(driverClasses));
   }

   /**
    * Returns the blank definition a new database starts from.
    *
    * @param principal the current user.
    *
    * @return a {@code CUSTOM} definition with an empty name, no network location and no
    *         credentials.
    */
   @GetMapping(value = "/databases/template", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDatabaseDefinition getDatabaseTemplate(Principal principal) {
      DataSourceSettingsModel model = databaseDatasourcesService.getDefaultDatabase(principal);

      return toWizDefinition(model.dataSource());
   }

   /**
    * Reads an existing database's connection settings.
    *
    * <p>Gated on WRITE rather than READ, matching the native
    * {@code DatabaseDatasourcesController.getDataSourceModel}: the response is the connection's
    * configuration — host, port, user name, driver class, JDBC or custom URL, pool properties —
    * which is what an editor needs and what a reader of the data has no business seeing.
    * {@code DatabaseDatasourcesService} does not check this itself; it uses the principal only to
    * decide the {@code deletable} flag.</p>
    *
    * @param path      the database's full repository path.
    * @param principal the current user.
    *
    * @return the settings, with the password suppressed.
    *
    * @throws UnsupportedDatasourceException if the path names a data source that is not a JDBC
    *                                        database — a tabular source has no equivalent settings
    *                                        and is edited elsewhere.
    */
   @GetMapping(value = "/databases/definition", produces = MediaType.APPLICATION_JSON_VALUE)
   @Secured({
      @RequiredPermission(
         resourceType = ResourceType.DATA_SOURCE, actions = ResourceAction.WRITE
      )
   })
   public WizDatabaseDefinition getDatabaseDefinition(
      @PermissionPath @RequestParam("path") String path, Principal principal)
      throws Exception
   {
      String database = requirePath(path);

      return toWizDefinition(requireJdbcDefinition(database, principal));
   }

   /**
    * Suggests the connection test query for a database type.
    *
    * <p>The type is checked against the list {@code getDatabaseMeta} offers before it is used.
    * {@code SQLHelper} answers an unrecognized type with its generic base helper, so an unchecked
    * value would come back as a plausible {@code SELECT 1} attributed to a database the editor
    * cannot even configure; a rejection is the honest answer.</p>
    *
    * @param type   the database type identifier.
    * @param driver the JDBC driver class. Only consulted for {@code CUSTOM}, whose real product is
    *               only knowable from its driver.
    *
    * @return the query, or a null query when the type has no known default.
    */
   @GetMapping(value = "/databases/default-test-query", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDefaultTestQuery getDefaultTestQuery(
      @RequestParam("type") String type,
      @RequestParam(value = "driver", required = false) String driver)
   {
      if(!offeredDatabaseTypes().contains(type)) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown database type: " + type);
      }

      String dbType = type;

      if(CustomDatabaseType.TYPE.equals(dbType)) {
         dbType = uqlConfig.getJDBCType(driver);
      }

      SQLHelper helper = SQLHelper.getSQLHelper(Objects.toString(dbType, "").toLowerCase());

      return new WizDefaultTestQuery(helper.getConnectionTestQuery());
   }

   /**
    * Opens a connection with the supplied settings without saving them.
    *
    * <p>Requires WRITE on {@code path} whenever one is given, and nothing at all when it is
    * omitted. The asymmetry is the whole point: naming an existing database turns this into a
    * credential read. The password of an unchanged connection is recovered server-side (see
    * {@code oldName} below) and then used to connect to whatever host the request's own definition
    * names, so without the check a caller who cannot read the database at all could recover its
    * password by pointing the test at a host they control. A request with no path is creating a
    * connection that does not exist yet: there is no stored credential to recover and the whole
    * definition, password included, is already the caller's own.</p>
    *
    * <p>The condition is why this is an explicit {@code SecurityEngine} call and not a
    * {@code @Secured} annotation, which would have to demand the permission unconditionally and
    * would then reject the legitimate "test before creating" case outright.</p>
    *
    * @param request   the settings to test, and the path of the database they came from when it
    *                  already exists.
    * @param principal the current user.
    *
    * @return whether the connection succeeded, and the server's account of why not.
    */
   @PostMapping(value = "/databases/test", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizConnectionTestResult testDatabaseConnection(
      @RequestBody WizDatabaseTestRequest request, Principal principal)
      throws Exception
   {
      WizDatabaseDefinition definition = request == null ? null : request.definition();

      if(definition == null) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "definition is required");
      }

      String path = normalizePath(request.path());

      if(path != null) {
         requireDataSourcePermission(path, ResourceAction.WRITE, principal);
      }
      else {
         // A draft opens a connection to a host and credentials the caller supplies, so it is
         // limited to a caller who could create a data source; otherwise any logged-in user could
         // use the server to probe arbitrary hosts. Same rule as the XMLA and additional-connection
         // draft tests and the tabular connector endpoints.
         requireCreatePermission(null, principal);
      }

      // Same reason as on update: without oldName the stored password cannot be recovered, so a
      // test of an otherwise-unchanged connection would connect with an empty password and fail.
      DatabaseDefinition database = toDatabaseDefinition(definition, lastSegment(path));

      // Test with the stored URL properties too, or a green test would not prove the saved source
      // connects.
      if(path != null) {
         try {
            WizDatabaseMapper.carryOverUneditedInfo(
               databaseDatasourcesService.getDatabaseDefinition(path, principal), database);
         }
         catch(RuntimeException ex) {
            LOG.debug("No stored definition to carry settings from for {}: {}", path,
                      ex.getMessage());
         }
      }

      ConnectionStatus status;

      try {
         status = databaseDatasourcesService.testDataSourceConnection(
            path == null ? "" : path, database, principal, false);
      }
      catch(MessageException ex) {
         // A business refusal, for example a cloud-secret id the caller may not use. Reported with
         // its text instead of escaping as the generic 500.
         return new WizConnectionTestResult(false, ex.getMessage());
      }

      return new WizConnectionTestResult(status != null && status.isConnected(),
                                         status == null ? null : status.getStatus());
   }

   /**
    * Creates a database in a folder.
    *
    * <p>Always saves with the {@code create} action, i.e. the equivalent of the native editor's
    * {@code create=true}. The native "blank new database" route passes {@code create=false} with the
    * parent folder as its path, which cannot ever succeed — that lookup necessarily finds no data
    * source and reports "Datasource Lost" — so it is not reproduced here.</p>
    *
    * <p>The permission check up front is defence in depth rather than the only gate:
    * {@code saveDatabase} refuses an unauthorized create on its own, but only after it has resolved
    * the folder and read the repository.</p>
    *
    * @param request   the parent folder and the new database.
    * @param principal the current user.
    *
    * @return the saved path, or the reason the save was rejected.
    */
   @PostMapping(value = "/databases/create", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDatabaseSaveResult createDatabase(@RequestBody WizDatabaseCreateRequest request,
                                               Principal principal)
      throws Exception
   {
      WizDatabaseDefinition definition = request == null ? null : request.definition();
      String name = requireName(definition);
      WizDatasourceNames.requireValidDatasourceName(name);
      String parentPath = normalizePath(request.parentPath());

      requireCreatePermission(parentPath, principal);

      // oldName stays null: a database that does not exist yet has no stored password to recover,
      // and a non-null value would send the recovery lookup after an unrelated data source.
      DatabaseDefinition database = toDatabaseDefinition(definition, null);
      ConnectionStatus status;

      try {
         String savePath = parentPath == null ? "" : parentPath;
         // Audit under "Data Source/<path>" like the Portal/EM save; a create is not a rename, so
         // there is no action error.
         String auditPath = databaseDatasourcesService.getDataSourceAuditPath(
            savePath, database, principal);
         status = databaseDatasourcesService.saveDatabase(
            savePath, toSettingsModel(database), ActionRecord.ACTION_NAME_CREATE, auditPath, null,
            principal);
      }
      catch(MessageException ex) {
         return refused(ex);
      }

      return toSaveResult(status, parentPath == null ? name : parentPath + "/" + name);
   }

   /**
    * Updates an existing database's connection settings.
    *
    * <p>Gated the same way as the read, and for a reason the internal check does not cover:
    * {@code saveDatabase} does verify WRITE, but this method has by then already read the stored
    * definition in order to carry {@code unasgn} and the credential reference forward. The gate
    * belongs at the entry point, before anything is read.</p>
    *
    * @param path       the database's current full repository path. Also the sole source of
    *                   {@code oldName} — see the class javadoc.
    * @param definition the new settings.
    * @param principal  the current user.
    *
    * @return the saved path, which differs from {@code path} when the connection was renamed, or
    *         the reason the save was rejected.
    *
    * @throws UnsupportedDatasourceException if the path names a data source that is not a JDBC
    *                                        database.
    */
   @PostMapping(value = "/databases/update", produces = MediaType.APPLICATION_JSON_VALUE)
   @Secured({
      @RequiredPermission(
         resourceType = ResourceType.DATA_SOURCE, actions = ResourceAction.WRITE
      )
   })
   public WizDatabaseSaveResult updateDatabase(@PermissionPath @RequestParam("path") String path,
                                               @RequestBody WizDatabaseDefinition definition,
                                               Principal principal)
      throws Exception
   {
      String database = requirePath(path);
      String name = requireName(definition);

      // Only a real rename is checked: a stored name that predates the rule must stay re-savable.
      if(!name.equals(lastSegment(database))) {
         WizDatasourceNames.requireValidDatasourceName(name);
      }

      String actionName = databaseDatasourcesService.getActionName(database, name);

      // The save path treats a path with no data source behind it as a parent folder and would
      // silently create a second database instead of updating one. This is the check the native
      // controller performs with create=false.
      if(!ActionRecord.ACTION_NAME_EDIT.equals(actionName)) {
         return new WizDatabaseSaveResult(false, "DATASOURCE_LOST", null);
      }

      DatabaseDefinition current = requireJdbcDefinition(database, principal);
      DatabaseDefinition updated = toDatabaseDefinition(definition, lastSegment(database));
      carryOverUneditedSettings(current, updated, definition.unasgn());

      ConnectionStatus status;

      try {
         // The audit path is resolved before the save, while the old path still exists, and a
         // rename is recorded as the native save does.
         String auditPath = databaseDatasourcesService.getDataSourceAuditPath(
            database, updated, principal);
         String actionError = name.equals(lastSegment(database)) ? null : "new Name:" + name;
         status = databaseDatasourcesService.saveDatabase(
            database, toSettingsModel(updated), actionName, auditPath, actionError, principal);
      }
      catch(MessageException ex) {
         return refused(ex);
      }

      int index = database.lastIndexOf('/');

      return toSaveResult(status, index < 0 ? name : database.substring(0, index + 1) + name);
   }

   /**
    * Creates a folder in the data source repository.
    *
    * <p>Gated by the same rule as {@link #createDatabase}: WRITE on the parent folder, or, at the
    * root only, the standalone {@code CREATE_DATA_SOURCE} grant. {@code addDatasourceFolder} itself
    * performs no duplicate check and no permission check — the native
    * {@code DataSourceController} guards both in the caller, and this mirrors that rather than
    * relying on the service to catch either.</p>
    *
    * <p>{@code userScope} is passed through from {@link #requireCreatePermission}: {@code true} only
    * when the caller reached this endpoint on the strength of the standalone
    * {@code CREATE_DATA_SOURCE} grant, with no WRITE on the parent folder itself. That flag is what
    * grants such a caller personal READ/WRITE/DELETE on the new folder — the same "create in my own
    * scope" affordance the native controller applies for the identical case. Without it, that caller
    * would have no permission entry on the folder they just created and no WRITE on the root to
    * inherit from, and would be locked out of it immediately after creating it.</p>
    *
    * @param request   the parent folder and the new folder's name.
    * @param principal the current user.
    *
    * @return the new folder's path, or {@code DUPLICATE_NAME} when a folder or data source of that
    *         name already exists in the parent.
    *
    * <p><b>Known limitations, both pre-existing in the underlying repository API rather than
    * introduced here:</b> the duplicate check is advisory, not atomic with the create that follows —
    * two concurrent requests for the same name can both pass it, the same race
    * {@code checkTabularDuplicateName} already has on the tabular create path. And neither this
    * endpoint nor the native {@code DataSourceController.addDatasourceFolder} it mirrors confirms that
    * {@code parentPath} names an existing folder before creating inside it, so a caller with WRITE on
    * a broad ancestor can create a folder under a path that does not exist.</p>
    */
   @PostMapping(value = "/datasources/folders/create", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizFolderSaveResult createFolder(@RequestBody WizFolderCreateRequest request,
                                           Principal principal)
      throws Exception
   {
      String name = requireFolderName(request == null ? null : request.name());
      String parentPath = normalizePath(request.parentPath());

      boolean userScope = requireCreatePermission(parentPath, principal);

      String path = parentPath == null ? name : parentPath + "/" + name;
      CheckDuplicateResponse duplicate = dataSourceBrowserService.checkFolderDuplicate(path);

      if(duplicate != null && duplicate.isDuplicate()) {
         return WizFolderSaveResult.failed(WizFolderSaveResult.DUPLICATE_NAME);
      }

      String auditPath = Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER, path, principal);

      try {
         dataSourceBrowserService.addDatasourceFolder(path, auditPath, principal, userScope);
      }
      catch(MessageException ex) {
         LOG.info("Data source folder create rejected for \"{}\": {}", path, ex.getMessage());
         return WizFolderSaveResult.failed(WizFolderSaveResult.UNKNOWN, ex.getMessage());
      }

      return WizFolderSaveResult.ok(path);
   }

   /**
    * Renames a folder in the data source repository.
    *
    * <p>Gated on WRITE on the folder itself, matching the native
    * {@code DataSourceController.renameDatasourceFolder}'s {@code @Secured} annotation. This gate is
    * this endpoint's own responsibility, not {@code dataSourceBrowserService.renameFolder}'s: that
    * method's own internal permission check evaluates {@code securityEngine.checkPermission(...)} but
    * never inspects the boolean it returns, and the deeper {@code XEngine.updateDataSourceFolder} call
    * it leads to has its own {@code checkPermission} hardcoded to always return {@code true} ("NO-OP,
    * just for remote") — so nothing downstream of this endpoint enforces anything, and a denial here
    * is the only gate that exists.</p>
    *
    * <p>Needs its own duplicate-name check first, for the same reason {@link #createFolder} does:
    * {@code renameFolder} does not check whether the new path collides with a sibling. Skipped when
    * the computed new path is unchanged from the old one — a same-name "rename" is a no-op, not a
    * collision with itself.</p>
    *
    * @param request   the folder's current path and its new name.
    * @param principal the current user.
    *
    * @return the folder's new path, or {@code DUPLICATE_NAME} when a folder or data source of that
    *         name already exists in the parent.
    */
   @PostMapping(value = "/datasources/folders/rename", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizFolderSaveResult renameFolder(@RequestBody WizFolderRenameRequest request,
                                           Principal principal)
      throws Exception
   {
      String path = requirePath(request == null ? null : request.path());
      String name = requireFolderName(request == null ? null : request.name());

      requireFolderPermission(path, ResourceAction.WRITE, principal);

      String parent = DataSourceFolder.getParentName(path);
      String newPath = parent == null ? name : parent + "/" + name;

      if(!newPath.equals(path)) {
         CheckDuplicateResponse duplicate = dataSourceBrowserService.checkFolderDuplicate(newPath);

         if(duplicate != null && duplicate.isDuplicate()) {
            return WizFolderSaveResult.failed(WizFolderSaveResult.DUPLICATE_NAME);
         }
      }

      String auditPath = Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER, path, principal);
      String targetEntityPath =
         Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER, newPath, principal);
      String savedPath;

      try {
         savedPath = dataSourceBrowserService.renameFolder(
            path, name, auditPath, targetEntityPath, principal);
      }
      catch(MessageException ex) {
         LOG.info("Data source folder rename rejected for \"{}\": {}", path, ex.getMessage());
         return WizFolderSaveResult.failed(WizFolderSaveResult.UNKNOWN, ex.getMessage());
      }

      return WizFolderSaveResult.ok(savedPath);
   }

   /**
    * Deletes one or more data sources and/or data source folders in a single call.
    *
    * <p>Neither {@code dataSourceBrowserService.deleteDataSourceFolder} nor {@code
    * datasourcesService.deleteDataSource} performs a permission check anywhere in its own call
    * chain — the native controller's {@code @Secured} annotation is the only place that check
    * happens today, and this controller reaches the services directly, bypassing it. The explicit
    * {@code securityEngine.checkPermission} guard below is this endpoint's own replacement for
    * that annotation.</p>
    *
    * <p>Each item is tried independently: a permission denial, a dependency conflict or an
    * unexpected exception on one item is reported in that item's own result and does not stop the
    * rest of the batch from being attempted — unlike the native {@code deleteDataSources}, which
    * always forces, and unlike a single-item native delete, which has no batch to abort in the
    * first place.</p>
    *
    * @param request   the items to delete and whether to force past a dependency conflict.
    * @param principal the current user.
    *
    * @return one outcome per requested item, in request order.
    */
   @PostMapping(value = "/datasources/delete", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDatasourceDeleteResult deleteDatasources(
      @RequestBody WizDatasourceDeleteRequest request, Principal principal)
      throws Exception
   {
      List<WizDatasourceDeleteItemResult> results = new ArrayList<>();
      List<WizDatasourceRef> items = request == null || request.items() == null
         ? List.of() : request.items();
      boolean force = request != null && request.force();

      for(WizDatasourceRef item : items) {
         try {
            ResourceType type = item.folder()
               ? ResourceType.DATA_SOURCE_FOLDER : ResourceType.DATA_SOURCE;

            if(!WizUtil.checkPermission(securityEngine, principal, type, item.path(), ResourceAction.DELETE)) {
               results.add(new WizDatasourceDeleteItemResult(
                  item.path(), false, WizDatasourceDeleteItemResult.PERMISSION_DENIED, null, null));
               continue;
            }

            if(item.folder()) {
               FolderDeleteResult folderResult = dataSourceBrowserService.deleteDataSourceFolderResult(
                  item.path(),
                  Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER, item.path(), principal),
                  force, principal);

               if(folderResult.status() != null) {
                  results.add(new WizDatasourceDeleteItemResult(
                     item.path(), false, WizDatasourceDeleteItemResult.HAS_DEPENDENCIES,
                     folderResult.status().getStatus(), null));
               }
               else {
                  results.add(new WizDatasourceDeleteItemResult(
                     item.path(), true, null, null, folderResult.deletedDataSources()));
               }
            }
            else {
               ConnectionStatus status = datasourcesService.deleteDataSource(item.path(),
                  databaseDatasourcesService.getDataSourceAuditPath(
                     item.path(), nameOnlyDefinition(item.name()), principal),
                  force);

               if(status != null) {
                  results.add(new WizDatasourceDeleteItemResult(
                     item.path(), false, WizDatasourceDeleteItemResult.HAS_DEPENDENCIES,
                     status.getStatus(), null));
               }
               else {
                  results.add(new WizDatasourceDeleteItemResult(item.path(), true, null, null, null));
               }
            }
         }
         catch(Exception ex) {
            LOG.warn("Failed to delete {}: {}", item.path(), ex.getMessage());
            results.add(new WizDatasourceDeleteItemResult(
               item.path(), false, WizDatasourceDeleteItemResult.UNKNOWN, null, null));
         }
      }

      return new WizDatasourceDeleteResult(results);
   }

   /**
    * Checks whether moving the given items to a folder would collide with an existing name.
    *
    * <p>No permission gate: {@code checkItemsDuplicate} performs none itself, and this is
    * advisory-only, the same posture as every other duplicate-name pre-check this controller
    * forwards.</p>
    *
    * @param request the items that would move, and the destination folder.
    *
    * @return whether at least one item's name is already taken at the destination.
    */
   @PostMapping(value = "/datasources/move/checkDuplicate", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizMoveCheckDuplicateResult checkMoveDuplicate(
      @RequestBody WizMoveCheckDuplicateRequest request)
      throws Exception
   {
      List<WizDatasourceRef> items = request == null || request.items() == null
         ? List.of() : request.items();
      DataSourceInfo[] infos = toDataSourceInfos(items);
      CheckDuplicateResponse response = dataSourceBrowserService.checkItemsDuplicate(
         infos, normalizePath(request == null ? null : request.targetPath()));

      return new WizMoveCheckDuplicateResult(response != null && response.isDuplicate());
   }

   /**
    * Moves one or more data sources and/or data source folders to a single destination folder.
    *
    * <p>{@code moveDataSource} already performs its own full permission check per item — WRITE on
    * the destination folder, and DELETE on the item's current location — so, unlike delete, this
    * endpoint adds no permission guard of its own. What it does add:</p>
    *
    * <ul>
    * <li>A self-descendant guard, checked here before the native call at all: {@code
    * moveDataSource} has no such check, and letting a folder move into its own descendant through
    * would hand the registry a rename that moves a folder inside itself.</li>
    * <li>Translating the {@code MessageException} the native call throws on a permission denial
    * into a reported result instead of an uncaught exception.</li>
    * <li>Issuing one native call per item instead of one call for the whole array: {@code
    * moveDataSource} aborts its entire batch on the first exception, so each surviving command is
    * issued one at a time here specifically so one item's failure does not prevent attempting the
    * rest.</li>
    * </ul>
    *
    * @param request   the items to move, and the destination folder.
    * @param principal the current user.
    *
    * @return one outcome per requested item, in request order.
    */
   @PostMapping(value = "/datasources/move", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizMoveResult moveDatasources(@RequestBody WizMoveRequest request, Principal principal)
      throws Exception
   {
      String targetPath = normalizePath(request == null ? null : request.targetPath());
      List<WizDatasourceRef> items = request == null || request.items() == null
         ? List.of() : request.items();
      List<WizMoveItemResult> results = new ArrayList<>();
      List<MoveCommand> commands = new ArrayList<>();

      for(WizDatasourceRef item : items) {
         String itemName = lastSegment(item.path());
         String newPath = targetPath == null ? itemName : targetPath + "/" + itemName;

         if(item.folder() && targetPath != null &&
            (targetPath.equals(item.path()) || targetPath.startsWith(item.path() + "/")))
         {
            results.add(new WizMoveItemResult(
               item.path(), newPath, false, WizMoveItemResult.SELF_DESCENDANT));
            continue;
         }

         MoveCommand cmd = new MoveCommand();
         cmd.setOldPath(item.path());
         cmd.setPath(newPath);
         cmd.setName(itemName);
         cmd.setType(item.folder()
            ? PortalDataType.DATA_SOURCE_FOLDER.name() : PortalDataType.DATA_SOURCE.name());
         commands.add(cmd);
      }

      for(MoveCommand cmd : commands) {
         try {
            // moveDataSource reports a permission denial and every other refusal (occupied
            // target, data source ancestor, additional connection, unloadable source) as the
            // same MessageException, so the two permissions it checks are checked here first, with
            // the same rules, to tell them apart. PERMISSION_DENIED is only ever this check.
            if(!movePermitted(cmd, principal)) {
               results.add(new WizMoveItemResult(
                  cmd.getOldPath(), cmd.getPath(), false, WizMoveItemResult.PERMISSION_DENIED));
               continue;
            }

            dataSourceBrowserService.moveDataSource(new MoveCommand[] { cmd }, principal);
            results.add(new WizMoveItemResult(cmd.getOldPath(), cmd.getPath(), true, null));
         }
         catch(MessageException ex) {
            results.add(new WizMoveItemResult(
               cmd.getOldPath(), cmd.getPath(), false, WizMoveItemResult.REJECTED, ex.getMessage()));
         }
         catch(Exception ex) {
            LOG.warn("Failed to move {} -> {}: {}", cmd.getOldPath(), cmd.getPath(), ex.getMessage());
            results.add(new WizMoveItemResult(
               cmd.getOldPath(), cmd.getPath(), false, WizMoveItemResult.UNKNOWN));
         }
      }

      return new WizMoveResult(results);
   }

   /**
    * Reports which of the given items have an outer dependency, and why.
    *
    * <p>What the delete confirmation dialog calls before the user confirms, so a conflict can be
    * shown up front instead of only being discovered from a refused {@code force=false} delete
    * attempt. Calling this first is optional: the delete endpoint enforces the same rule itself.</p>
    *
    * @param request   the data sources and/or folders to check.
    * @param principal the current user, whose permissions decide which data sources of a folder
    *                  are reported.
    *
    * @return one message per item that has a conflict, keyed by path. An item with no conflict has
    *         no entry.
    */
   @PostMapping(value = "/datasources/checkOuterDependencies", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizDependencyCheckResult checkOuterDependencies(
      @RequestBody WizCheckDependenciesRequest request, Principal principal)
   {
      Map<String, String> messagesByPath = new LinkedHashMap<>();
      List<WizDatasourceRef> items = request == null || request.items() == null
         ? List.of() : request.items();

      for(WizDatasourceRef item : items) {
         if(item == null || item.path() == null) {
            continue;
         }

         try {
            // as the native check, only the user who may delete the item learns its
            // dependencies; the item is left out otherwise, as the delete reports it denied
            ResourceType type = item.folder()
               ? ResourceType.DATA_SOURCE_FOLDER : ResourceType.DATA_SOURCE;

            if(!WizUtil.checkPermission(
               securityEngine, principal, type, item.path(), ResourceAction.DELETE))
            {
               continue;
            }

            if(item.folder()) {
               datasourcesService.checkDataSourceFolderOuterDependencies(item.path(), principal);
            }
            else {
               datasourcesService.checkDataSourceOuterDependencies(item.path());
            }
         }
         catch(DependencyException ex) {
            messagesByPath.put(item.path(), ex.getMessage(true));
         }
         catch(Exception ex) {
            LOG.warn("Failed to check dependencies for {}: {}", item.path(), ex.getMessage());
            messagesByPath.put(item.path(), ex.getMessage());
         }
      }

      return new WizDependencyCheckResult(messagesByPath);
   }

   /**
    * The two permissions {@code moveDataSource} demands per item, mirrored: WRITE on the
    * destination path as a folder, and DELETE on the item's current path.
    */
   private boolean movePermitted(MoveCommand cmd, Principal principal) throws Exception {
      ResourceType sourceType = PortalDataType.DATA_SOURCE_FOLDER.name().equals(cmd.getType())
         ? ResourceType.DATA_SOURCE_FOLDER : ResourceType.DATA_SOURCE;

      return WizUtil.checkPermission(securityEngine,
            principal, ResourceType.DATA_SOURCE_FOLDER, cmd.getPath(), ResourceAction.WRITE) &&
         WizUtil.checkPermission(securityEngine, principal, sourceType, cmd.getOldPath(), ResourceAction.DELETE);
   }

   /** Builds a definition carrying only a name, matching what {@code getDataSourceAuditPath} needs. */
   private static DatabaseDefinition nameOnlyDefinition(String name) {
      DatabaseDefinition definition = new DatabaseDefinition();
      definition.setName(name);
      return definition;
   }

   /**
    * Builds the minimal {@code DataSourceInfo} array {@code checkItemsDuplicate} needs.
    *
    * <p>That call only ever reads {@code path()} from each element, but {@code DataSourceInfo} is
    * an {@code @Value.Immutable} record, so every other required field still needs some value.
    * The placeholders below are never read by the call this array is built for.</p>
    */
   private static DataSourceInfo[] toDataSourceInfos(List<WizDatasourceRef> items) {
      DataSourceInfo[] infos = new DataSourceInfo[items.size()];

      for(int i = 0; i < items.size(); i++) {
         WizDatasourceRef item = items.get(i);
         String name = item.name() == null ? lastSegment(item.path()) : item.name();
         infos[i] = DataSourceInfo.builder()
            .name(name)
            .path(item.path())
            .type(NameLabelTuple.builder().name(name).label(name).build())
            .createdDateLabel("")
            .dateFormat("")
            .editable(false)
            .deletable(false)
            .hasSubFolder(false)
            .build();
      }

      return infos;
   }

   /**
    * Fails unless the caller holds the action on a data source.
    *
    * <p>Throws {@code java.lang.SecurityException}, which is what {@code SecuredAspect} throws for
    * the annotated endpoints, so a denial from here and a denial from an annotation reach
    * {@code WizControllerErrorHandler} — and the client — as the same 403.</p>
    */
   private void requireDataSourcePermission(String path, ResourceAction action, Principal principal)
      throws Exception
   {
      if(!WizUtil.checkPermission(securityEngine, principal, ResourceType.DATA_SOURCE, path, action)) {
         throw new SecurityException(
            "Unauthorized access to data source \"" + path + "\" by user " + principal);
      }
   }

   /**
    * Fails unless the caller holds the action on a data source folder. See
    * {@link #requireDataSourcePermission} — same reasoning, {@code ResourceType.DATA_SOURCE_FOLDER}
    * instead of {@code DATA_SOURCE}.
    */
   private void requireFolderPermission(String path, ResourceAction action, Principal principal)
      throws Exception
   {
      if(!WizUtil.checkPermission(securityEngine, principal, ResourceType.DATA_SOURCE_FOLDER, path, action)) {
         throw new SecurityException(
            "Unauthorized access to data source folder \"" + path + "\" by user " + principal);
      }
   }

   /**
    * Fails unless the caller may create a database in a folder.
    *
    * <p>The rule is the one {@code DataSourceController} applies to its {@code newDatasourceEnabled}
    * flag: WRITE on the parent folder, or, at the root only, the standalone
    * {@code CREATE_DATA_SOURCE} grant that lets a user own data sources without holding the root
    * folder. The native controller's fuller rule set is not reproduced — this is a guard in front of
    * {@code saveDatabase}, which enforces the real thing.</p>
    *
    * @return whether the ONLY grant that let the caller through was the standalone
    *         {@code CREATE_DATA_SOURCE} permission, i.e. they hold no WRITE on the parent folder
    *         itself. {@code createDatabase} ignores this — {@code saveDatabase} grants the creator
    *         ownership of the new database itself — but {@code createFolder} needs it: that is the
    *         exact case where the caller would otherwise have no permission on the folder they just
    *         created. See the {@code userScope} note on {@code createFolder}.
    */
   private boolean requireCreatePermission(String parentPath, Principal principal) throws Exception {
      boolean root = parentPath == null;
      boolean writeOnParent = WizUtil.checkPermission(securityEngine,
         principal, ResourceType.DATA_SOURCE_FOLDER, root ? "/" : parentPath, ResourceAction.WRITE);

      if(writeOnParent) {
         return false;
      }

      boolean createDataSourceOnly = root && WizUtil.checkPermission(securityEngine,
         principal, ResourceType.CREATE_DATA_SOURCE, "*", ResourceAction.ACCESS);

      if(!createDataSourceOnly) {
         throw new SecurityException("Unauthorized access to data source folder \"" +
                                        (root ? "/" : parentPath) + "\" by user " + principal);
      }

      return true;
   }

   /** The database type identifiers the editor offers, i.e. what {@code getDatabaseMeta} returns. */
   private Set<String> offeredDatabaseTypes() {
      Set<String> types = new LinkedHashSet<>();

      for(DriverAvailability.DriverInfo driver :
         offeredDrivers(databaseDatasourcesService.getDriverAvailability()))
      {
         types.add(driver.getType());
      }

      return types;
   }

   private static List<DriverAvailability.DriverInfo> offeredDrivers(DriverAvailability availability)
   {
      List<DriverAvailability.DriverInfo> drivers = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      if(availability == null || availability.getDrivers() == null) {
         return drivers;
      }

      for(DriverAvailability.DriverInfo driver : availability.getDrivers()) {
         String type = driver == null ? null : driver.getType();

         // Several driver beans can share one type identifier (DB2 and Sybase each ship more than
         // one driver class), and the editor offers the type, not the driver.
         if(type == null || EXCLUDED_DATABASE_TYPES.contains(type) || !seen.add(type)) {
            continue;
         }

         drivers.add(driver);
      }

      return drivers;
   }

   private List<WizDatasourceEntry> toEntries(List<DataSourceInfo> infos) {
      List<WizDatasourceEntry> entries = new ArrayList<>();

      if(infos == null) {
         return entries;
      }

      for(DataSourceInfo info : infos) {
         if(info != null) {
            entries.add(toEntry(info));
         }
      }

      return entries;
   }

   private WizDatasourceEntry toEntry(DataSourceInfo info) {
      String nodeType = info.type() == null ? null : info.type().name();
      boolean folder = isFolder(nodeType);
      String sourceType = null;
      String databaseType = null;
      String annotationClass = null;
      String id = null;

      if(!folder) {
         try {
            XDataSource dataSource = xrepository.getDataSource(info.path());

            if(dataSource != null) {
               sourceType = dataSource.getType();
               id = ensureDataSourceId(info.path());

               if(dataSource instanceof JDBCDataSource jdbcDataSource) {
                  databaseType = jdbcDataSource.getDatabaseTypeString();
               }

               annotationClass = annotationClassOf(dataSource);
            }
         }
         catch(Throwable ex) {
            // One unreadable data source — a missing driver, a broken definition — must not take
            // the whole listing down with it. The row still renders, just without a type.
            LOG.debug("Failed to resolve the type of data source {}: {}", info.path(),
                      ex.getMessage());
            annotationClass = UNKNOWN;
         }
      }

      return new WizDatasourceEntry(info.name(), info.path(), id, nodeType, folder, sourceType,
                                    databaseType, annotationClass, ANNOTATION_TARGET_THRESHOLD,
                                    info.createdBy(), info.createdDate(), info.editable(),
                                    info.deletable(), info.hasSubFolder());
   }

   /**
    * Gets the stable id of a data source, null if it has none and none can be assigned.
    */
   private static String ensureDataSourceId(String path) {
      try {
         return DataSourceRegistry.getRegistry().ensureDataSourceId(path);
      }
      catch(Throwable ex) {
         LOG.warn("Failed to get the id of data source {}: {}", path, ex.getMessage());
         return null;
      }
   }

   /**
    * Decides how a data source can be annotated. See {@link WizDatasourceEntry} for what each value
    * means to the portal.
    *
    * <p>The question is answered from the QUERY class rather than the data source, because what
    * distinguishes these cases is how targets are discovered, and that lives on the query. The query
    * class also owns the {@code endpoints.json} resource, which is the whole of the
    * {@code ENDPOINT_CATALOG} test.</p>
    *
    * <p>Order matters and runs specific to general. {@code EndpointJsonQuery} extends
    * {@code RestJsonQuery}, so testing for REST first would classify all 65 catalogued connectors as
    * needing documentation they do not need.</p>
    */
   private String annotationClassOf(XDataSource dataSource) {
      String type = dataSource.getType();

      if(dataSource instanceof JDBCDataSource) {
         return JDBC;
      }

      // An OLAP cube has a query class but no tabular catalog SPI, so the query-class rules below
      // would sort it into the METADATA default; cubes are not annotatable as tables.
      if(dataSource instanceof XMLADataSource) {
         return CUBE;
      }

      Class<?> queryClass;

      try {
         String className = uqlConfig.getQueryClass(type);

         if(className == null) {
            return UNKNOWN;
         }

         queryClass = uqlConfig.getClass(type, className);
      }
      catch(Throwable ex) {
         // A connector whose plugin is absent cannot be classified. Saying UNKNOWN keeps that
         // distinct from "classified as not annotatable", which the portal reports very differently.
         LOG.debug("Failed to load the query class for type {}: {}", type, ex.getMessage());
         return UNKNOWN;
      }

      if(queryClass == null) {
         return UNKNOWN;
      }

      Class<?> runtimeClass;

      try {
         runtimeClass = resolveRuntimeClass(type);
      }
      catch(Throwable ex) {
         // Same "plugin absent" reasoning as the query-class load above: a declared runtime that
         // fails to load must not silently fall through into classifyQueryClass and get sorted as
         // DOCUMENT_REQUIRED/METADATA by default. It is UNKNOWN, full stop.
         LOG.debug("Failed to load the runtime class for type {}: {}", type, ex.getMessage());
         return UNKNOWN;
      }

      return classifyQueryClass(queryClass, runtimeClass);
   }

   /**
    * The runtime class {@code Config} has on file for this data source type, or {@code null} when
    * none is declared (a type with no declared runtime is not the same as a plugin that failed to
    * load, which this method signals by throwing, mirroring {@code annotationClassOf}'s existing
    * query-class handling above).
    *
    * <p>Pure class lookup -- {@code Config.getClass} calls {@code Class.forName}, never a
    * constructor -- so this instantiates nothing.</p>
    *
    * <p>Package-private, not private: so a unit test can resolve a runtime class through the
    * real {@code Config} registry directly, the same way {@code classifyQueryClass} was pulled
    * out of this method so it can be exercised without standing up a plugin registry.</p>
    */
   Class<?> resolveRuntimeClass(String type) throws ClassNotFoundException {
      String runtimeClassName = uqlConfig.getRuntime(type);
      return runtimeClassName == null ? null : uqlConfig.getClass(type, runtimeClassName);
   }

   /**
    * The classification itself, separated from how the class was obtained so it can be exercised
    * without standing up a plugin registry.
    *
    * @param runtimeClass the data source type's declared {@code TabularRuntime} class, or
    *                      {@code null} when it declares none -- passing {@code null} here is
    *                      indistinguishable from omitting the check entirely, which is exactly the
    *                      pre-existing behavior this parameter must not disturb for every type that
    *                      declares no runtime.
    */
   static String classifyQueryClass(Class<?> queryClass, Class<?> runtimeClass) {
      if(ScriptedQuery.class.isAssignableFrom(queryClass)) {
         return UNSUPPORTED;
      }

      // Resource lookup rather than a class-name test: shipping an endpoints.json IS the property
      // being asked about, and core cannot reference the connector classes to test them directly.
      if(queryClass.getResource("endpoints.json") != null) {
         return ENDPOINT_CATALOG;
      }

      // The runtime is the authoritative "can this be annotated without a document" fact --
      // TabularCatalogService.resolveProvider tests the SAME interface on the SAME class of
      // object at call time, so this makes the two agree by construction. Placed before
      // isRestQuery, not before ScriptedQuery/endpoints.json: a query that is unsupported or
      // already catalogued must stay that way even if its runtime happens to also implement the
      // SPI -- those two questions ("can this run at all", "does it ship a machine-readable
      // catalog already") are more specific than "does the runtime know how to list datasets".
      if(runtimeClass != null && TabularCatalogProvider.class.isAssignableFrom(runtimeClass)) {
         return METADATA;
      }

      if(isRestQuery(queryClass)) {
         return DOCUMENT_REQUIRED;
      }

      if(SelectableTabularQuery.class.isAssignableFrom(queryClass)) {
         return FILE;
      }

      return METADATA;
   }

   /**
    * Convenience overload for a caller with no runtime-class information. Equivalent to passing
    * {@code null}: with no runtime class, the SPI check above cannot fire, so this behaves exactly
    * as {@code classifyQueryClass} did before the runtime signal was added.
    *
    * <p>{@code annotationClassOf} above is the only production caller of the two-argument form,
    * and it always passes a runtime class (resolved via {@link #resolveRuntimeClass}); a new
    * production caller reaching for this single-argument overload is opting out of the SPI
    * signal, not picking a convenient default.</p>
    */
   static String classifyQueryClass(Class<?> queryClass) {
      return classifyQueryClass(queryClass, null);
   }

   /**
    * Whether the query descends from the REST base class, by name.
    *
    * <p>{@code AbstractRestQuery} lives in a connector module that core does not depend on, so it
    * cannot be named directly. Walking the superclass chain keeps this to one string rather than
    * enumerating every REST query type.</p>
    */
   private static boolean isRestQuery(Class<?> queryClass) {
      for(Class<?> c = queryClass; c != null; c = c.getSuperclass()) {
         if(REST_QUERY_CLASS.equals(c.getName())) {
            return true;
         }
      }

      return false;
   }

   /**
    * Loads a database definition, rejecting anything that is not a JDBC database.
    *
    * <p>{@code getDatabaseDefinition} answers null rather than throwing for a tabular data source.
    * Letting that null through would be worse than an error: on the read path the client would get
    * an empty body, and on the save path {@code saveDatabase} would return the same null it returns
    * for success, so a save that did nothing at all would be reported as having worked.</p>
    */
   private DatabaseDefinition requireJdbcDefinition(String path, Principal principal)
      throws Exception
   {
      DatabaseDefinition definition;

      try {
         definition = databaseDatasourcesService.getDatabaseDefinition(path, principal);
      }
      catch(RuntimeException ex) {
         // The service throws a bare RuntimeException for a path with no data source, which would
         // leave as the generic 500 "StyleBI-side bug". Anything else is a real fault.
         if(xrepository.getDataSource(path) == null) {
            throw new ResponseStatusException(
               HttpStatus.NOT_FOUND, "No data source at \"" + path + "\"");
         }

         throw ex;
      }

      if(definition == null) {
         String sourceType = null;

         try {
            XDataSource dataSource = xrepository.getDataSource(path);
            sourceType = dataSource == null ? null : dataSource.getType();
         }
         catch(Throwable ex) {
            LOG.debug("Failed to resolve the type of data source {}: {}", path, ex.getMessage());
         }

         throw new UnsupportedDatasourceException(path, sourceType);
      }

      return definition;
   }

   /**
    * Copies forward the settings the wiz editor does not expose.
    *
    * <p>Every field of the stored definition that the wire contract omits would otherwise be reset
    * to its default by an update, since the definition handed to the save path is built from
    * scratch. Three are worth preserving. {@code unasgn} governs whether users with no explicit
    * grant are denied data. The cloud-secret credential reference replaces the user name and
    * password entirely. Clearing either through a connection edit would be a silent security
    * change. The URL properties (and the Access data source name) are the third: the formatted
    * URL would otherwise lose them. They are carried only when the type is unchanged. A credential
    * reference the caller did set is kept as sent, see
    * {@link WizDatabaseMapper#carryOverCredentialReference}.</p>
    */
   private static void carryOverUneditedSettings(DatabaseDefinition current,
                                                 DatabaseDefinition updated,
                                                 Boolean requestedUnasgn)
   {
      WizDatabaseMapper.carryOverUneditedSettings(current, updated, requestedUnasgn);
   }

   /**
    * Wraps a definition for the save path.
    *
    * <p>{@code permissions} is left null deliberately: the save path writes whatever permissions it
    * is handed as long as their {@code changed} flag survives, and the wiz portal has no permission
    * editor whose intent that could reflect. {@code additionalDataSources} is left null for the same
    * reason — a non-null value there is read as the complete list and would delete every additional
    * connection the database has.</p>
    */
   private static DataSourceSettingsModel toSettingsModel(DatabaseDefinition definition) {
      return DataSourceSettingsModel.builder()
         .dataSource(definition)
         .uploadEnabled(false)
         .build();
   }

   /**
    * Turns the save path's status string into a result the client can branch on.
    *
    * <p>A business failure arrives as an English string inside a successful call, and a null status
    * means the save went through.</p>
    */
   /**
    * A save the server refused with a message (a cloud-secret id the caller may not use, a name
    * that clashes with a folder, ...). {@code reason} stays {@code UNKNOWN} so clients that switch
    * on it do not change; the text rides in {@code message}.
    */
   private static WizDatabaseSaveResult refused(MessageException ex) {
      LOG.info("Database save rejected: {}", ex.getMessage());

      return new WizDatabaseSaveResult(false, "UNKNOWN", null, ex.getMessage());
   }

   private static WizDatabaseSaveResult toSaveResult(ConnectionStatus status, String path) {
      String reason = status == null ? null : status.getStatus();

      if(reason == null) {
         return new WizDatabaseSaveResult(true, null, path);
      }

      String code = SAVE_FAILURE_REASONS.get(reason);

      if(code == null) {
         // Not swallowed: the client only ever sees UNKNOWN, so the original wording has to be
         // recoverable from the server log for anyone diagnosing it.
         LOG.warn("Unrecognized database save status for {}: {}", path, reason);
         code = "UNKNOWN";
      }

      return new WizDatabaseSaveResult(false, code, null);
   }

   private WizDatabaseDefinition toWizDefinition(DatabaseDefinition definition) {
      return mapper.toWizDefinition(definition);
   }

   /**
    * Base-source conversion: the mapper leaves {@code unasgn} alone (an additional connection never
    * takes it from the wire), so the caller's own choice is applied here. Null leaves the default,
    * and the update path then carries the stored value over.
    */
   private DatabaseDefinition toDatabaseDefinition(WizDatabaseDefinition definition,
                                                   String oldName)
   {
      DatabaseDefinition result = mapper.toDatabaseDefinition(definition, oldName);

      if(definition.unasgn() != null) {
         result.setUnasgn(definition.unasgn());
      }

      return result;
   }

   private static String requirePath(String path) {
      String normalized = normalizePath(path);

      if(normalized == null) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "path is required");
      }

      return normalized;
   }

   private static String requireName(WizDatabaseDefinition definition) {
      if(definition == null) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "definition is required");
      }

      String name = definition.name() == null ? null : definition.name().trim();

      if(name == null || name.isEmpty()) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
      }

      return name;
   }

   private static String requireFolderName(String rawName) {
      String name = rawName == null ? null : rawName.trim();

      if(name == null || name.isEmpty()) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
      }

      if(name.contains("/") || ".".equals(name) || "..".equals(name)) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "name must be a single path segment");
      }

      WizDatasourceNames.requireValidFolderName(name);

      return name;
   }

   private static String lastSegment(String path) {
      if(path == null) {
         return null;
      }

      int index = path.lastIndexOf('/');

      return index < 0 ? path : path.substring(index + 1);
   }

   private static boolean isFolder(String nodeType) {
      if(nodeType == null) {
         return false;
      }

      try {
         return FOLDER_TYPES.contains(PortalDataType.valueOf(nodeType));
      }
      catch(IllegalArgumentException ex) {
         // A node type this build does not know about is treated as a leaf, which is the safe
         // default: the client will not try to descend into it.
         return false;
      }
   }

   /**
    * Maps the browser's notion of "no folder" onto the services', which take null for the root but
    * are given an empty string or a slash by clients that build the path by concatenation.
    */
   private static String normalizePath(String path) {
      if(path == null || path.isBlank() || "/".equals(path)) {
         return null;
      }

      return path;
   }

   private static final Set<PortalDataType> FOLDER_TYPES = EnumSet.of(
      PortalDataType.FOLDER,
      PortalDataType.DATA_SOURCE_FOLDER,
      PortalDataType.DATA_SOURCE_ROOT_FOLDER,
      PortalDataType.DATA_MODEL_FOLDER,
      PortalDataType.VPM_FOLDER,
      PortalDataType.PRIVATE_WORKSHEETS_FOLDER,
      PortalDataType.SHARED_WORKSHEETS_FOLDER);

   /**
    * Database types the wiz editor cannot configure. Access needs a file upload for the .mdb, and
    * ODBC needs the server to enumerate its DSNs; neither has a form here, so neither is offered.
    *
    * <p>Only the Access entry currently does anything: no ODBC {@code DatabaseType} bean is
    * registered, so no driver ever reports that identifier. It is kept so that registering one
    * would not silently put an unconfigurable type in the dropdown.</p>
    */
   private static final Set<String> EXCLUDED_DATABASE_TYPES =
      Set.of(AccessDatabaseType.TYPE, JDBCDataSource.ODBC);

   /** The save path's status strings, mapped to codes the client can branch on. */
   private static final Map<String, String> SAVE_FAILURE_REASONS = Map.of(
      "Duplicate", "DUPLICATE_NAME",
      "Duplicate Folder", "DUPLICATE_FOLDER",
      "Datasource Lost", "DATASOURCE_LOST",
      "Invalid Folder", "INVALID_FOLDER");

   /** Cap on one re-test call: the status service starts a thread and a connection per path. */
   static final int MAX_REFRESH_PATHS = 20;

   private static final Logger LOG = LoggerFactory.getLogger(WizDatabaseController.class);

   private final DataSourceBrowserService dataSourceBrowserService;
   private final DataSourceStatusService dataSourceStatusService;
   private final DatabaseDatasourcesService databaseDatasourcesService;
   private final DatabaseTypeService databaseTypeService;
   private final SecurityEngine securityEngine;
   private final Config uqlConfig;
   private final XRepository xrepository;
   private final EndpointCatalogReader endpointCatalogReader;
   private final DatasourcesService datasourcesService;
   private final WizDatabaseMapper mapper;

   /** Annotation classes. See {@link WizDatasourceEntry} for what each one means to the portal. */
   private static final String JDBC = "JDBC";
   private static final String FILE = "FILE";
   private static final String METADATA = "METADATA";
   private static final String ENDPOINT_CATALOG = "ENDPOINT_CATALOG";
   private static final String DOCUMENT_REQUIRED = "DOCUMENT_REQUIRED";
   private static final String UNSUPPORTED = "UNSUPPORTED";
   private static final String UNKNOWN = "UNKNOWN";
   private static final String CUBE = "CUBE";

   /** Named rather than imported: it lives in a connector module core does not depend on. */
   private static final String REST_QUERY_CLASS = "inetsoft.uql.rest.AbstractRestQuery";

   /**
    * See {@link WizDatasourceEntry#annotationTargetThreshold()}. Global for every connector: of the
    * connectors this threshold can affect, only Salesforce on a large org has enough sobjects to
    * cross it, and a typical JDBC schema stays well under it, so annotating a source that size today
    * sees no behavior change.
    */
   static final int ANNOTATION_TARGET_THRESHOLD = 500;
}
