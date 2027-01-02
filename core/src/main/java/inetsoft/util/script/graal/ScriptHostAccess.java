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
package inetsoft.util.script.graal;

import inetsoft.sree.SreeEnv;
import inetsoft.uql.viewsheet.internal.FormUtil;
import inetsoft.util.script.FormulaContext;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;

/**
 * Single audit point for script Java interop security. Builds the HostAccess
 * member policy (annotation-driven + curated target-type mappings) and the
 * class-lookup allow-list that gates Java.type(...).
 */
public final class ScriptHostAccess {
   private ScriptHostAccess() {
   }

   // Deny-list ported verbatim from SecureClassShutter. Checked AFTER the exact
   // allow-list (ALLOWED_CLASSES) but BEFORE the operator-supplied
   // extras (script.java.allowed.classes) and the allowed prefixes — see classFilter().
   // Dangerous packages — any class whose FQCN equals or starts with "<pkg>." is blocked.
   private static final Set<String> BLOCKED_PACKAGES = Set.of(
      "java.lang.reflect",
      "java.lang.invoke",
      "java.security",
      "java.net",
      "java.io",
      "java.nio",
      "java.util.concurrent",
      "javax.script",
      "sun.",
      "com.sun.",
      "jdk.internal.",
      "java.lang.management",
      "javax.management",
      "java.rmi",
      "javax.naming",
      "java.sql",
      "javax.sql",
      "org.xml.sax",
      "javax.xml",
      "java.beans",
      "inetsoft.sree.security",
      "inetsoft.report.internal.license",
      "inetsoft.storage",
      "inetsoft.util.config",
      "inetsoft.util.health",
      "inetsoft.util.log",
      // the GraalJS engine internals themselves — the "inetsoft.util.script."
      // allow-prefix would otherwise expose GraalJavaScriptEngine /
      // ScriptTimeoutGuard / ScriptHostAccess etc. to Java.type(...)
      "inetsoft.util.script.graal",
      // GraalVM/Truffle engine internals — comOrg=true would otherwise permit
      // Java.type('org.graalvm.polyglot.Context'), enabling sandbox escape via
      // Context.create().eval(unrestricted script).
      "org.graalvm",
      "com.oracle",
      // Bug #77466: JDK packages under the java.awt allowance whose classes load
      // a class named by a string and hand it out
      "java.awt.datatransfer",
      "java.awt.dnd",
      // Bug #77466: library packages that load, construct or call classes and
      // members named by strings, evaluate expressions, or reach files, the
      // network or the cluster. Blocked even when javascript.java.com_org is on
      // or javascript.java.packages names them. Not exhaustive: the set of such
      // libraries is open-ended, which is why com_org is off by default.
      "org.springframework",
      "org.apache.commons.lang3.reflect",
      "org.apache.commons.lang3.builder",
      "org.apache.commons.beanutils",
      "org.apache.commons.collections",
      "org.apache.commons.collections4",
      "org.apache.commons.text",
      "org.apache.commons.io",
      "org.apache.commons.net",
      "org.apache.commons.fileupload",
      "org.codehaus.groovy",
      "org.apache.groovy",
      "org.apache.ignite",
      "org.apache.logging",
      "org.apache.ivy",
      "org.apache.avro",
      "org.apache.lucene",
      "org.apache.derby",
      "org.apache.hc",
      "org.apache.http",
      "org.hsqldb",
      "org.postgresql",
      "org.eclipse",
      "org.hibernate",
      "org.jboss",
      "org.aspectj",
      "org.objenesis",
      "org.objectweb",
      "org.yaml",
      "org.thymeleaf",
      "org.quartz",
      "org.liquibase",
      "org.jdbi",
      "org.jsoup",
      "org.mockito",
      "org.testcontainers",
      "com.fasterxml",
      "com.esotericsoftware",
      "com.google.common.reflect",
      "com.google.inject",
      "com.github.jknack",
      "com.github.spullara",
      "com.github.dockerjava",
      "com.jcraft",
      "com.zaxxer",
      // Bug #77467: c3p0 + mchange-commons build a pooled DataSource from
      // script-supplied settings. HikariCP (com.zaxxer) and jdbi3 (org.jdbi),
      // listed above, are the other connection-pool / SQL-access libraries on the
      // runtime classpath.
      "com.mchange",
      // Bug #78064: the mxgraph codec, also denied by type in hostAccess()
      "inetsoft.graph.mxgraph.io"
   );

   // Specific dangerous classes that are blocked by exact name.
   private static final Set<String> BLOCKED_CLASSES = Set.of(
      "java.lang.System",
      "java.lang.Runtime",
      "java.lang.Process",
      "java.lang.ProcessBuilder",
      "java.lang.Class",
      "java.lang.ClassLoader",
      "java.lang.Thread",
      "java.lang.ThreadDeath",
      "java.lang.ThreadGroup",
      "java.lang.ThreadLocal",
      "java.lang.InheritableThreadLocal",
      "java.lang.SecurityManager",
      "java.lang.Package",
      "java.lang.Compiler",
      "java.util.ServiceLoader",
      // Bug #79846: Formatter(String fileName) creates/truncates a server file with
      // script-chosen content, and out() hands back the raw java.io Writer. Use
      // String.format instead. The type deny also covers Formatter instances.
      "java.util.Formatter",
      // Bug #79846: ICC_Profile.write(String) creates/overwrites a server file and
      // getInstance(String) opens any path (existence oracle). The type deny covers
      // subclass instances; the subclass names are listed so lookups fail by name too.
      "java.awt.color.ICC_Profile",
      "java.awt.color.ICC_ProfileRGB",
      "java.awt.color.ICC_ProfileGray",
      "java.awt.Desktop",
      // Bug #78490: Toolkit.getImage/createImage(String) read a local image file
      "java.awt.Toolkit",
      "javax.swing.JFileChooser",
      "java.io.File",
      "java.io.FileInputStream",
      "java.io.FileOutputStream",
      "java.io.FileReader",
      "java.io.FileWriter",
      "java.io.RandomAccessFile",
      "java.net.URL",
      "java.net.URLConnection",
      "java.net.HttpURLConnection",
      "java.net.Socket",
      "java.net.ServerSocket",
      "java.net.DatagramSocket",
      "java.net.MulticastSocket",
      "inetsoft.util.ThreadPool",
      "inetsoft.util.Plugins",
      "inetsoft.util.IndexStorage",
      "inetsoft.util.XMLIndexedStorage",
      "inetsoft.util.BlobIndexedStorage",
      // its statics hand out the raw executing ScriptScope (bypassing ScopeProxy
      // and the read-only principal view) and the thread's restricted flag that
      // gates runQuery from the web. Internal plumbing, never script API. (#77348)
      "inetsoft.util.script.FormulaContext",
      // same for getExecScriptable()/pushExecScriptable(); its script-facing
      // functions are bound as globals, not looked up by name (#77348)
      "inetsoft.util.script.JavaScriptEngine",
      // Bug #77466: resolve class names to classes, or rebuild objects from bytes;
      // the rest of the package is plain string and value helpers
      "org.apache.commons.lang3.ClassUtils",
      "org.apache.commons.lang3.SerializationUtils"
   );

   // Tier 1: curated exact-match safe classes. Finalized by audit in Task 6.4,
   // aligned with the proven SecureClassShutter baseline. Note some of these
   // live in packages that appear in BLOCKED_PACKAGES (e.g. java.sql,
   // inetsoft.sree.security) — the exact-allow check in classFilter() runs
   // BEFORE the package deny check so these specific classes still load.
   private static final Set<String> ALLOWED_CLASSES = Set.of(
      "java.lang.Math", "java.lang.String", "java.lang.Integer", "java.lang.Long",
      "java.lang.Double", "java.lang.Float", "java.lang.Boolean", "java.lang.Character",
      "java.lang.Byte", "java.lang.Short", "java.lang.Number", "java.lang.Object",
      "java.util.ArrayList", "java.util.HashMap", "java.util.HashSet", "java.util.LinkedList",
      "java.util.TreeMap", "java.util.TreeSet", "java.util.List", "java.util.Arrays",
      "java.util.Date", "java.util.Calendar", "java.util.GregorianCalendar", "java.util.TimeZone",
      "java.util.Locale", "java.util.UUID", "java.util.regex.Pattern", "java.util.regex.Matcher",
      "java.text.SimpleDateFormat", "java.text.DecimalFormat", "java.text.NumberFormat",
      "java.math.BigDecimal", "java.math.BigInteger",
      "java.sql.Date", "java.sql.Time", "java.sql.Timestamp",
      "inetsoft.sree.web.HttpServiceRequest",
      "inetsoft.sree.security.DestinationUserNameProviderPrincipal",
      "inetsoft.util.XTimestamp"
   );

   // Tier 2: our own API package prefixes.
   private static final List<String> ALLOWED_PREFIXES = List.of(
      "inetsoft.graph.", "inetsoft.report.", "inetsoft.uql.",
      "inetsoft.sree.script.", "inetsoft.util.audit.templates.",
      "inetsoft.util.script.", "inetsoft.analytic.composition.event."
   );

   // Tier 3: broad JDK package prefixes (ported from SecureClassShutter /
   // JavaScriptEngine.initScope final stage). Reached only after the basic-class
   // filters above; for java.util/java.text these catch the spi fall-throughs,
   // while java.awt admits the full package (minus exact BLOCKED_CLASSES like
   // java.awt.Desktop). This restores the main-branch Rhino allow-list that the
   // initial GraalJS cutover narrowed away (e.g. java.awt.Color). (#75423)
   private static final String[] DEFAULT_JAVA_PKGS = { "java.awt", "java.text", "java.util" };

   private static final Set<String> PRIMITIVE_ARRAY_SIGNATURES = Set.of(
      "[B", "[S", "[I", "[J", "[F", "[D", "[C", "[Z"
   );

   // Replaces Java.type and Java.to with wrappers that test the class name first
   // (see installTypeLookupCheck). A non-string name is refused rather than
   // converted, so the name tested is the name looked up. Java.to's type may also
   // be a type Java.type returned. The wrappers use only what they captured when
   // installed, so a script that changes a built-in prototype cannot change them.
   private static final String TYPE_LOOKUP_CHECK_JS =
      "(function(allowed, guarded, ops) {" +
      "  var J = Java, javaType = J.type, javaTo = J.to, isType = J.isType, TE = TypeError;" +
      // Bug #79860: a class that declares JVM-global mutators is handed to the script
      // as a stand-in that omits them. Everything the stand-in code uses is captured here
      // as a value, and the host class is held only by the Java function inv, never passed
      // to a function a script can replace, so no script-visible built-in is a way to it.
      "  var hasInst = Symbol.hasInstance, defProp = Object.defineProperty;" +
      "  var freeze = Object.freeze;" +
      "  var cache = Object.create(null);" +
      "  var guard = function(members, inv) {" +
      "     var F = function() { return inv(2, '', ...arguments); };" +
      "     var method = function(k) {" +
      "        defProp(F, k, {value: function() { return inv(0, k, ...arguments); }," +
      "           enumerable: true});" +
      "     };" +
      "     var member = function(k) {" +
      "        defProp(F, k, {get: function() { return inv(1, k); }, enumerable: true});" +
      "     };" +
      "     for(var i = 0; i < members.length; i++) {" +
      "        var m = members[i];" +
      "        if(m.charAt(0) === 'm') { method(m.substring(2)); } else { member(m.substring(2)); }" +
      "     }" +
      "     defProp(F, hasInst, {value: function(x) { return inv(3, '', x); }});" +
      // the stand-in is cached per context, so keep scripts from adding state to it
      "     freeze(F.prototype); freeze(F);" +
      "     return F;" +
      "  };" +
      "  var check = function(name) {" +
      "     if(typeof name !== 'string') {" +
      "        throw new TE('Java.type expects one string argument');" +
      "     }" +
      "     if(!allowed(name)) {" +
      "        throw new TE('Access to host class ' + name + ' is not allowed.');" +
      "     }" +
      "  };" +
      "  Object.defineProperty(J, 'type', {value: function type(name) {" +
      "     check(name); var c = cache[name];" +
      "     if(c !== undefined) { return c; }" +
      "     var m = guarded(name);" +
      "     if(m === null) { return javaType(name); }" +
      "     return (cache[name] = guard(m, ops(name, javaType))); }," +
      "writable: false, configurable: false, enumerable: false});" +
      "  Object.defineProperty(J, 'to', {value: function to(value, name) {" +
      "     if(arguments.length < 2) { return javaTo(value); }" +
      "     if(!isType(name)) { check(name); }" +
      "     return javaTo(value, name); }," +
      "     writable: false, configurable: false, enumerable: false});" +
      "})";

   private static final Set<String> PRIMITIVE_TYPES = Set.of(
      "boolean", "byte", "char", "short", "int", "long", "float", "double");

   private static volatile HostAccess hostAccess;
   // the type denies of hostAccess(), type -> includeSubclasses; set before it
   private static volatile Map<Class<?>, Boolean> deniedTypes;

   public static HostAccess hostAccess() {
      if(hostAccess == null) {
         synchronized(ScriptHostAccess.class) {
            if(hostAccess == null) {
               HostAccess.Builder builder = HostAccess.newBuilder()
                  // allow @Export-annotated instance members and all public access
                  // on class-filter-allowed types (e.g. Java.type('java.lang.Math').max)
                  .allowAccessAnnotatedBy(HostAccess.Export.class)
                  .allowPublicAccess(true)
                  .allowArrayAccess(true)
                  .allowListAccess(true)
                  .allowMapAccess(true)
                  .allowIterableAccess(true)
                  .allowIteratorAccess(true)
                  // Rhino parity: Rhino auto-adapted a JS function to a single-method
                  // Java interface, so scripts could pass a lambda where a functional
                  // interface is expected (e.g. Stream.filter(Predicate),
                  // Stream.forEach(Consumer) via graph shape scripting). GraalJS refuses
                  // this by default ("Unsupported target type"); allow a guest function
                  // to implement any @FunctionalInterface-annotated type. This is the
                  // same allowance the built-in HostAccess.ALL/EXPLICIT presets use, and
                  // it does not widen class reachability (still gated by classFilter) or
                  // permit implementing arbitrary/abstract types. (#75690)
                  .allowImplementationsAnnotatedBy(FunctionalInterface.class);

               // Bug #78064: every type deny goes through TypeDenies, which also records
               // it for isTypeDenied(). A denyAccess call made on the builder directly
               // would be enforced by Graal but missed by the helpers that construct a
               // class named by a script.
               TypeDenies denies = new TypeDenies(builder);

               denies
                  // FIX 2: Deny reflective escape paths even when allowPublicAccess(true) is set.
                  // denyAccess takes precedence over allowPublicAccess for the listed classes.
                  // denyAccess(Object.class, false) blocks only methods declared on Object itself
                  // (getClass, wait, notify, etc.) without affecting methods declared on subclasses.
                  // This prevents d.getClass().getClassLoader().loadClass(...) escapes.
                  .deny(Object.class, false)
                  .deny(Class.class)
                  .deny(ClassLoader.class)
                  .deny(java.lang.reflect.Method.class)
                  .deny(java.lang.reflect.Field.class)
                  .deny(java.lang.reflect.Constructor.class)
                  .deny(java.lang.reflect.AccessibleObject.class)
                  .deny(System.class)
                  .deny(Runtime.class)
                  .deny(Process.class)
                  .deny(ProcessBuilder.class)
                  .deny(Thread.class)
                  // Bug #77497: a public static is shared by every script context and by
                  // Java code in the JVM, and a script can reach the statics of a class by
                  // more than one route (Java.type, the legacy package shim, the class
                  // globals). Member access is decided here per declaring type on all of
                  // them, so shared mutable statics are taken out of script reach by type:
                  // - a thread-local carries state from one script run to whatever runs
                  //   next on that thread; scripts cannot name the type already
                  //   (BLOCKED_CLASSES), and no script API hands one out
                  .deny(ThreadLocal.class)
                  // - the constant holders the StyleConstant and Chart scopes are built
                  //   from declare only constants, some of them shared mutable arrays and
                  //   page sizes; scripts read them through those scopes, which hand out
                  //   copies (ConstantScope). Exact type only: the members of the classes
                  //   that implement or extend them are unaffected
                  .deny(inetsoft.report.StyleConstants.class, false)
                  .deny(inetsoft.report.composition.region.ChartConstants.class, false)
                  // Bug #77348: the #77255 read-only principal view is applied only
                  // where the engine converts a value for a script (toGuest). A raw
                  // host call (a Spring holder, VariableTable.get('__principal__'),
                  // a runtime sheet's getUser()) returns the live principal
                  // unconverted, and allowPublicAccess would expose its setters. So
                  // deny, by type, every member of the objects that are or hold the
                  // live session identity, or that decide which identity a session
                  // trusts. Deny is by the member's declaring class, so the extra
                  // interfaces a principal implements are listed too: Graal reports
                  // their methods as declared by the interface, not the principal.
                  .deny(java.security.Principal.class)
                  // SRPrincipal.getClientUserID() is the live ClientInfo IdentityID
                  // that getName()/getIdentityID() are computed from
                  .deny(inetsoft.util.LogPrincipal.class)
                  // readExternal resets an object's whole state; only the
                  // interface-declared methods, not every Externalizable class
                  .deny(java.io.Externalizable.class, false)
                  // DestinationUserNameProviderPrincipal is a Principal, but Graal
                  // reports getDestinationUserName() as declared by this interface
                  .deny(org.springframework.messaging.simp.user
                           .DestinationUserNameProvider.class, false)
                  // the principal's user identity holder
                  .deny(inetsoft.sree.ClientInfo.class)
                  // setUser/setBaseUser/setVPMUser swap which principal a session
                  // trusts without touching the principal itself
                  .deny(inetsoft.report.composition.execution.ViewsheetSandbox.class)
                  .deny(inetsoft.report.composition.execution.AssetQuerySandbox.class)
                  // every live session's sheet, its user and its sandbox
                  .deny(inetsoft.report.composition.RuntimeSheet.class)
                  // the engine (static WorksheetEngine.getWorksheetService(),
                  // ViewsheetEngine), which hands out every user's sheets on the node
                  .deny(inetsoft.report.composition.WorksheetService.class)
                  // Bug #77827, #77828: the asset engine, its storage and the
                  // Java-side helpers and singletons under the allowed prefixes
                  // that read, write or delete stored state for an entry, org id or
                  // user name the caller supplies, with no principal check of their
                  // own. None is script API, and the deny is by type, so it holds on
                  // every route (Java.type, the legacy shim, an inherited static, an
                  // instance an API returns). Java callers are unaffected, so
                  // runQuery, VSUtil.getBookmarks, library functions and calc-table
                  // rendering still work. A deny does not cover members Graal
                  // attributes to an undenied supertype (AutoCloseable.close,
                  // PropertyChangeListener.propertyChange, DataCache), so no
                  // script-reachable method may return one of these instances;
                  // AssetUtil.getAssetRepository refuses a direct script caller.
                  // - the asset engine (AbstractAssetEngine, RepletEngine,
                  //   AnalyticEngine, RuntimeAssetEngine, StyleCore and so ReportSheet
                  //   and TabularSheet) and the raw storage getStorage() returns
                  .deny(inetsoft.uql.asset.AssetRepository.class)
                  .deny(inetsoft.sree.RepletRepository.class)
                  .deny(inetsoft.util.IndexedStorage.class)
                  // - asset readers that load a stored sheet for a minted entry with
                  //   no principal (LayoutTool covers VSLayoutTool and ReportLayoutTool,
                  //   whose public statics reach getNamedGroupAssembly)
                  .deny(inetsoft.uql.asset.sync.DependencyTool.class)
                  .deny(inetsoft.report.LayoutTool.class)
                  // ReportWorksheetProcessor, the only implementor, runs a stored
                  // worksheet for a minted entry (a null user loads it unchecked) and
                  // returns its data; XUtil.runQuery checks permission before using it
                  .deny(inetsoft.uql.asset.WorksheetProcessor.class)
                  // - storage services keyed by an org id the caller passes
                  .deny(inetsoft.report.LibManagerProvider.class)
                  .deny(inetsoft.report.LibManager.class)
                  .deny(inetsoft.uql.asset.EmbeddedTableStorage.class)
                  .deny(inetsoft.uql.asset.EmbeddedDataCacheHandler.class)
                  .deny(inetsoft.uql.asset.sync.DependencyStorageService.class)
                  .deny(inetsoft.uql.viewsheet.vslayout.DeviceRegistry.class)
                  // - per-user and node-wide state
                  .deny(inetsoft.uql.viewsheet.BookmarkLockManager.class)
                  .deny(inetsoft.report.composition.execution.AssetDataCache.class)
                  .deny(inetsoft.report.composition.execution
                           .DistributedTableCacheStore.class)
                  // Bug #85613: record() makes every session of any viewsheet, in any
                  // org, reject its cached results
                  .deny(inetsoft.report.composition.execution
                           .ViewsheetRefreshTimes.class)
                  // - the dependency and rename machinery
                  .deny(inetsoft.uql.asset.sync.RenameTransformHandler.class)
                  // Bug #77852: the rest of the rename pipeline. DependencyTransformer
                  // covers its public subclasses; RenameTransformTask$Rename and $Remove
                  // don't extend RenameTransformTask, so they are named
                  .deny(inetsoft.uql.asset.sync.DependencyTransformer.class)
                  .deny(inetsoft.uql.asset.sync.UpdateDependencyHandler.class)
                  .deny(inetsoft.uql.asset.sync.RenameTransformTask.class)
                  .deny(inetsoft.uql.asset.sync.RenameTransformTask.Rename.class)
                  .deny(inetsoft.uql.asset.sync.RenameTransformTask.Remove.class)
                  .deny(inetsoft.uql.asset.sync.LoadDependencyStorageTask.class)
                  .deny(inetsoft.uql.asset.sync.RenameTransformQueue.class)
                  // Bug #78228: the cluster task families, so a task added under an
                  // allowed package (e.g. LoadRenameQueueTask, which reloads and replays
                  // the rename queue) can't be constructed and the members the family
                  // declares can't be called, not just the leaves named above. This
                  // doesn't hide an interface method such as Runnable.run on an instance
                  // a script already holds. KeyValueTask covers every key-value task,
                  // SingletonTask every singleton-service task. CleanupTableCacheTask is a
                  // plain Runnable submitted by DistributedTableCacheStore, so it is named
                  .deny(inetsoft.storage.KeyValueTask.class)
                  .deny(inetsoft.sree.internal.cluster.SingletonTask.class)
                  .deny(inetsoft.report.composition.execution.CleanupTableCacheTask.class)
                  // the delete dependency checkers load a stored sheet through
                  // DependencyTool for the entry they are passed. DependencyChecker covers
                  // AssetDependencyChecker and ViewsheetDependencyChecker
                  .deny(inetsoft.uql.asset.delete.DependencyChecker.class)
                  .deny(inetsoft.uql.asset.delete.DeleteDependencyHandler.class)
                  .deny(inetsoft.uql.asset.UpdateAssetDependenciesHandler.class)
                  .deny(inetsoft.uql.asset.DependencyHandler.class)
                  .deny(inetsoft.report.internal.MVInfoClient.class)
                  // XUtil.getXIdentityFinder() resolves every user's roles, groups
                  // and org, and its getters return the live arrays
                  .deny(inetsoft.uql.util.XIdentityFinder.class)
                  // Bug #77421: the driver and data source registries load and
                  // initialize classes by name through plugin class loaders
                  // without consulting classFilter(); neither is script API
                  .deny(inetsoft.uql.util.Drivers.class)
                  .deny(inetsoft.uql.util.Config.class)
                  // JDBCHandler's statics do the same for driver classes and return
                  // live drivers and connections; TabularUtil's view helpers invoke
                  // the methods a view names on whatever bean they are passed. Both
                  // are used by Java callers only. (Bug #77467: the XHandler deny
                  // below now also covers JDBCHandler; this line is not load-bearing.)
                  .deny(inetsoft.uql.jdbc.JDBCHandler.class)
                  .deny(inetsoft.uql.tabular.TabularUtil.class)
                  // Bug #77467: classFilter() gates only the Java.type(...) lookup;
                  // it never consults member access on an object a script already
                  // holds. So once a script reaches any object that is or yields a
                  // live JDBC handle, every public method on it is callable
                  // (getConnection/createStatement/executeQuery/connect) no matter
                  // whether its class is in classFilter. There are many ways a script
                  // can get such an object (the pool factories, a pool library, the
                  // driver manager, a Driver on the classpath), so the fix is at the
                  // member layer: deny, by type, the connection-bearing JDBC types,
                  // which kills the operation on the held object however it was
                  // obtained. Deny on an interface covers its implementors and their
                  // construction/statics (verified against Graal 24.1.2), so the pool
                  // factory interface covers all three factory impls in one line.
                  // java.sql.Statement covers Prepared/CallableStatement (subtypes),
                  // and javax.sql.DataSource covers Hikari's HikariDataSource.
                  // java.sql.Types/Date/Time/Timestamp are value types with no
                  // connection methods and are untouched (they stay in ALLOWED_CLASSES
                  // at the type layer), so the form write-back API (createConnection ->
                  // DBScriptable, which keeps the Connection on the Java side and hands
                  // the script only XTableArray/primitives) still works.
                  .deny(javax.sql.DataSource.class)
                  .deny(javax.sql.ConnectionPoolDataSource.class)
                  .deny(javax.sql.XADataSource.class)
                  .deny(javax.sql.PooledConnection.class)
                  .deny(java.sql.Connection.class)
                  .deny(java.sql.Statement.class)
                  .deny(java.sql.Driver.class)
                  .deny(java.sql.DriverManager.class)
                  // the pool factory interface (covers Default/JNDI/Legacy impls, their
                  // statics and construction) and the Hikari pool types a script could
                  // drive directly (HikariConfig.setDriverClassName instantiates an
                  // arbitrary named class via internal reflection, bypassing classFilter)
                  .deny(inetsoft.uql.jdbc.ConnectionPoolFactory.class)
                  // (HikariDataSource extends HikariConfig, so this covers it too)
                  .deny(com.zaxxer.hikari.HikariConfig.class)
                  // unwrap()/isWrapperFor() let a held JDBC handle whose class is not
                  // public (Graal then reports the interface-declared method) hand
                  // out the vendor API behind it; nothing script-facing is a Wrapper
                  .deny(java.sql.Wrapper.class)
                  // Bug #77467 (R5): the query engine runs a query against the data
                  // source the query carries (XQuery.getDataSource()) with no
                  // data-source permission check. A script that builds a JDBCQuery
                  // over a JDBCDataSource it made itself and passes it to the manager
                  // or engine would run arbitrary SQL inside Java without ever
                  // receiving a Connection, so the member-layer java.sql denies above
                  // would not stop it. Deny the two engine-side execution entry points
                  // reachable from script (getXNodeTableLens/getXNode on the session
                  // manager, and the execute(...) family on the data service that
                  // XRepository/XEngine expose). Both are Java-caller APIs; the
                  // permission-checked, by-name script query path (XUtil.runQuery) is
                  // unaffected because it runs on the Java side.
                  .deny(inetsoft.report.XSessionManager.class)
                  .deny(inetsoft.uql.XDataService.class)
                  // Bug #77467 (round 1): the same cause has more Java-side helpers
                  // than the two entry points above. XAgent/JDBCAgent.getQueryData,
                  // ColumnCache.getColumnData, SQLTypes.getChildMetaData,
                  // JDBCUtil.getTableColumns and the XHandler family each take a data
                  // source or query from the caller and connect or run it with no
                  // permission check, and the pool properties a data source carries
                  // (e.g. connectionInitSql) run SQL on every new connection. Naming
                  // helpers one at a time keeps missing some, so close the source:
                  // scripts must not construct, configure or read data-source and
                  // query objects. A deny on the base classes covers every subclass
                  // (JDBC, XMLA, tabular and plugin connectors), their constructors,
                  // setters, getters (incl. credentials) and clone(). No script API
                  // hands these objects to scripts; the form write-back API
                  // (DBScriptable) holds its data source on the Java side.
                  .deny(inetsoft.uql.XDataSource.class)
                  .deny(inetsoft.uql.XQuery.class)
                  // ...and the Java-side factories that would otherwise build one from
                  // script input without the script touching an XDataSource member:
                  // the XML wrappers (parseXML instantiates and configures the data
                  // source or query an element describes), the registry
                  // (parseXDataSource2 does the same; getDataSource and the
                  // set/remove methods read and write the stored data sources with no
                  // permission check of their own) and the data source listings
                  // (createDataSource() returns a configured data source)
                  .deny(inetsoft.uql.XDataSourceWrapper.class)
                  .deny(inetsoft.uql.XQueryWrapper.class)
                  .deny(inetsoft.uql.service.DataSourceRegistry.class)
                  .deny(inetsoft.uql.DataSourceListing.class)
                  // Defense in depth for a data source or query a script still holds
                  // (e.g. one a Java API returned): deny the helpers that connect or
                  // run it. XAgent covers JDBCAgent/XMLAAgent, and XHandler covers
                  // JDBCHandler/XMLAHandler/TabularHandler. None is script API.
                  .deny(inetsoft.uql.util.XAgent.class)
                  .deny(inetsoft.uql.util.ColumnCache.class)
                  .deny(inetsoft.uql.service.XHandler.class)
                  .deny(inetsoft.uql.jdbc.util.SQLTypes.class)
                  .deny(inetsoft.uql.jdbc.util.JDBCUtil.class)
                  // DefaultMetaDataProvider (the only MetaDataProvider) runs metadata
                  // Java-side against whatever data source it is given, connecting
                  // with its stored credentials and no permission check
                  .deny(inetsoft.uql.util.MetaDataProvider.class)
                  .deny(inetsoft.uql.util.DefaultMetaDataProvider.class)
                  // XUtil.getSecurityProvider(), and the interfaces its providers'
                  // configuration and cache methods are declared by
                  .deny(inetsoft.sree.security.AuthenticationProvider.class)
                  .deny(inetsoft.sree.security.AuthorizationProvider.class)
                  .deny(inetsoft.sree.security.JsonConfigurableProvider.class)
                  .deny(inetsoft.sree.security.CachableProvider.class)
                  .deny(inetsoft.sree.security.AuthenticationChangeListener.class, false)
                  // Bug #78064: the mxgraph codec (its package is also blocked by name)
                  // constructs the class an XML node or a name gives it, reads and
                  // writes an object's state through its getters and setters by Java
                  // reflection with no member check, and keeps the codecs it registers
                  // in JVM-wide statics shared by every script. Only Java callers use
                  // it. mxObjectCodec covers every codec subclass
                  .deny(inetsoft.graph.mxgraph.io.mxCodec.class)
                  .deny(inetsoft.graph.mxgraph.io.mxCodecRegistry.class)
                  .deny(inetsoft.graph.mxgraph.io.mxObjectCodec.class)
                  .deny(inetsoft.graph.mxgraph.io.mxGdCodec.class)
                  // Bug #78079: #78064 stopped construction-by-name through the mxgraph
                  // codec, but the sandbox still keys its file/network boundary on class
                  // name (classFilter admits the inetsoft.graph./report./uql. prefixes;
                  // BLOCKED_PACKAGES blocks java.io/nio/net by name only) and never looks
                  // at what a method does. So any public member of an admitted,
                  // non-type-denied class that performs file/URL I/O with a
                  // script-controlled path, or that mints a java.io.File a script then
                  // feeds to a File-typed sink, runs that I/O for a restricted script even
                  // though the script cannot name java.io.* itself. Graal 24.1.2 has no
                  // member-level deny (HostAccess$Builder exposes only denyAccess(Class[,
                  // boolean]) with allowPublicAccess(true)), so each offending class is
                  // denied whole. The deny must sit on the class that DECLARES the
                  // raw-read/write member (the sink owner) and on the File-minting source,
                  // not on the input builder: BeanUtil.readPropertyValue builds a MetaImage
                  // around any ImageLocation, so denying MetaImage (not ImageLocation)
                  // closes getInputStream; and TransformDescriptor.getInputFile/
                  // getOutputFile re-open every File-typed sink regardless of other denies,
                  // so it must be denied too. None of these is script API (no shipped
                  // script references any of them); only Java callers use them, and a type
                  // deny limits only GUEST/script member access, so Java callers are
                  // unaffected. Image-only members (loadImage, getImage parity, #33237) are
                  // left reachable on purpose. mxUtils is NOT denied here: it also
                  // exposes the benign eval/loadImage script helpers, so its three raw
                  // I/O statics (readFile/writeFile/loadDocument) were relocated to the
                  // already-blocked inetsoft.graph.mxgraph.io package (mxFileIO) instead.
                  // -- confirmed reproduced (restricted script got raw content / a write):
                  .deny(inetsoft.report.internal.MetaImage.class)
                  .deny(inetsoft.report.pdf.CMap.class)
                  .deny(inetsoft.uql.util.filereader.CSVLoader.class)
                  .deny(inetsoft.uql.jdbc.drivers.DriverPluginGenerator.class)
                  // the File-minting source that feeds every File-typed sink
                  .deny(inetsoft.uql.erm.transform.TransformDescriptor.class)
                  // -- same class of defect (a public member reaches a file/the network or
                  // a File-minter/System.exit), denied for the same reason but not
                  // individually reproduced:
                  .deny(inetsoft.graph.internal.GDebug.class)
                  .deny(inetsoft.report.internal.graph.MapHelper.class)
                  .deny(inetsoft.report.afm.afm.AFMGenerator.class)
                  .deny(inetsoft.uql.erm.transform.ERMExporter.class)
                  // -- confirmed reproduced: mxSvgCanvas.drawShape on an embedded canvas
                  // (setEmbedded, declared here) copies the raw body of any URL whose
                  // string ends in .png/.jpg/.gif (getResource -> URL.openStream, e.g.
                  // http://... or file:/<any path>#.png) into the script-readable SVG
                  // DOM; the deny also closes getResource's getResourceAsStream classpath
                  // fallback. mxGraphViewImageReader.convert(String) opens any path with
                  // FileInputStream, a server-file existence oracle. Neither has a script
                  // API; mxCellRenderer.createSvgDocument builds a non-embedded canvas
                  // from Java and is unaffected
                  .deny(inetsoft.graph.mxgraph.canvas.mxSvgCanvas.class)
                  .deny(inetsoft.graph.mxgraph.reader.mxGraphViewImageReader.class)
                  // Bug #78490: Toolkit.getImage(String)/createImage(String) decode any
                  // local image file for the script, outside the
                  // javascript.getImageFunction.disabled switch the inetsoft loaders
                  // honor. java.awt is admitted whole and a Toolkit instance is also
                  // handed out by Component.getToolkit(), so the sink owner is denied by
                  // type (with its subclasses, e.g. the headless toolkit). Toolkit is not
                  // script API and no shipped script uses it
                  .deny(java.awt.Toolkit.class);

               builder
                  // legacy convenience: scripts pass JS numbers to Java APIs.
                  // The range check matters: Double::intValue narrows by Java
                  // cast, which CLAMPS anything past the int range to
                  // Integer.MAX_VALUE/MIN_VALUE rather than failing, so without
                  // it a whole 1e30 would silently arrive as 2147483647.
                  .targetTypeMapping(Double.class, Integer.class,
                                     d -> d != null && d == Math.floor(d) && !d.isInfinite()
                                        && fitsInInt(d),
                                     Double::intValue)
                  // Rhino parity: ToNumber(jsDate) yielded epoch millis, so scripts
                  // pass a JS Date where a numeric coordinate is expected (e.g.
                  // LabelForm.setTuple(double[]) with a date on a time axis). GraalJS
                  // refuses Date->double by default; map a Date/Instant to its epoch
                  // millis, matching TimeScale.map (Date -> getTime()). (#75423)
                  .targetTypeMapping(Instant.class, Double.class,
                                     inst -> inst != null,
                                     inst -> (double) inst.toEpochMilli())
                  // Rhino parity: a script value bound to a String parameter was
                  // coerced via ScriptRuntime.toString, so scripts pass a number or
                  // boolean where a String is declared -- e.g.
                  // XFormatInfo.setFormat(StyleConstant.NUMBER). GraalJS refuses it
                  // ("Cannot convert '3'(java.lang.Integer) to Java type
                  // 'java.lang.String': Invalid or lossy primitive coercion"), which
                  // broke a chart script on export. ScriptFunction already restores
                  // this for our own scriptable dispatch (#75693), but a call on a
                  // *raw host object* (`new inetsoft.uql.XFormatInfo` then
                  // `setFormat(...)`) goes through GraalJS invokeMember and never
                  // reaches ScriptFunction, so the same coercion is declared here and
                  // shares ScriptFunction.toStringValue so both paths agree -- notably
                  // on "3" rather than "3.0", and on not clamping a whole double
                  // outside the long range.
                  //
                  // LOWEST precedence is deliberate: it is the final pass of
                  // GraalJS overload selection, reached only once every other
                  // conversion tier has left every candidate inapplicable. So a
                  // type with both setX(int) and setX(String) still binds a whole
                  // number to the int overload several tiers earlier, and only a
                  // method whose sole candidate takes a String gets the
                  // conversion. (#76778)
                  .targetTypeMapping(Number.class, String.class,
                                     n -> n != null,
                                     ScriptFunction::toStringValue,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(Boolean.class, String.class,
                                     b -> b != null,
                                     ScriptFunction::toStringValue,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // Rhino parity: a script value bound to a boolean parameter was
                  // coerced via ScriptRuntime.toBoolean (JS truthiness), so scripts
                  // pass 1/0, a string or an object where a boolean is declared --
                  // e.g. table.setActionVisible('Edit', 1). GraalJS accepts only a
                  // JS boolean for a boolean parameter (primitive or Boolean
                  // wrapper alike). ScriptFunction.coerce restores this for our own
                  // scriptable dispatch, but a raw host object, host constructor and
                  // HostBeanProxy setter go through GraalJS interop, so the same
                  // coercion is declared here and shares
                  // ScriptFunction.toBooleanValue. Rhino truthiness applies, so the
                  // string 'false' is true. (Bug #81683)
                  //
                  // NON-null sources only, all at LOWEST (the last pass of overload
                  // selection). Never LOW: that is the loose tier where the default
                  // Object conversion lives, so a LOW mapping would re-target
                  // foo(Object) calls to foo(boolean). There is deliberately no null
                  // mapping either: it would turn a null/undefined bound to a Boolean
                  // wrapper (null = "unset", e.g. IntervalElement.setVisualStacked)
                  // into false. So null/undefined bound to a primitive boolean on
                  // this path still throws, as before; the omitted-argument-is-false
                  // behaviour (#75525) stays specific to ScriptFunction.
                  //
                  // Accepted consequence, same as the Double -> Integer mapping
                  // below: a numeric argument to a type declaring both a boolean and
                  // a String (or int, for a fractional number) overload of the same
                  // arity now reports "Multiple applicable overloads" instead of
                  // quietly binding to the String/int one, because the mappings
                  // land on this same final tier and neither is more specific.
                  .targetTypeMapping(Number.class, Boolean.class,
                                     n -> n != null,
                                     ScriptFunction::toBooleanValue,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(String.class, Boolean.class,
                                     str -> str != null,
                                     ScriptFunction::toBooleanValue,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // objects, arrays, dates and host values: always truthy
                  .targetTypeMapping(Value.class, Boolean.class,
                                     v -> v != null && !v.isNull() && !v.isBoolean()
                                        && !v.isNumber() && !v.isString(),
                                     v -> Boolean.TRUE,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // Rhino parity: Rhino narrowed a JS number to whatever primitive
                  // the selected overload declared, so a script could build a Java
                  // object from a computed, non-integral value. GraalJS refuses
                  // double->float and double->int as a lossy primitive coercion,
                  // which broke unchanged viewsheet scripts:
                  // `new java.awt.Color(0.5686, 0.7961, 0.2431)` -- the 0..1
                  // components Color(float,float,float) is for -- and
                  // `new java.awt.Dimension(60.96, 60.96)`, which has no
                  // non-integral overload at all. Both failed with "Invalid
                  // argument when instantiating 'java.awt.Color'/'java.awt.Dimension'".
                  // ScriptFunction.coerce already restores this for our own
                  // scriptable dispatch, but a host constructor, a call on a raw
                  // host object and a HostBeanProxy setter all go through GraalJS
                  // interop and never reach it, so the coercion is declared here.
                  //
                  // Both tiers are restricted to a finite value WITH a fractional
                  // part, so they are disjoint from the whole-number
                  // Double -> Integer mapping above and cannot change how a whole
                  // number binds.
                  //
                  // LOW for float, so it does take part in overload selection --
                  // java.awt.Color offers only (int,int,int) and
                  // (float,float,float), and without a mapping neither is
                  // applicable. LOW sits below the lossless tier, so a
                  // foo(double) overload is still chosen there and keeps full
                  // precision.
                  //
                  // Caveat worth knowing before extending this: LOW is the LOOSE
                  // tier, which is also where the default conversion to Object
                  // lives -- it is level with this mapping, not above it. So a
                  // type declaring foo(float) and foo(Object) but NO foo(double)
                  // resolves both at that tier, and float wins on specificity:
                  // a fractional argument that used to arrive at foo(Object) as
                  // a Double now arrives at foo(float). No such overload pair
                  // exists in the script-facing API today (inetsoft.graph is
                  // double-valued throughout), which is why LOW is safe here,
                  // but adding one would silently re-target it.
                  .targetTypeMapping(Double.class, Float.class,
                                     ScriptHostAccess::isFractional,
                                     Double::floatValue,
                                     HostAccess.TargetMappingPrecedence.LOW)
                  // LOWEST for the integral types -- the last pass of overload
                  // selection, so it applies only where every other conversion
                  // tier left every candidate inapplicable. It therefore cannot
                  // pull java.awt.Color onto its (int,int,int) constructor ahead
                  // of the float one, which the LOW mapping above already
                  // resolves a tier earlier; it reaches only the case where the
                  // declared parameter is the sole option, which is exactly
                  // java.awt.Dimension(int,int) (60.96 -> 60).
                  //
                  // Truncation is toward zero, matching Rhino (60.96 -> 60, not
                  // 61). Integer carries an explicit range guard so a value too
                  // large for an int fails loudly rather than silently clamping
                  // to Integer.MAX_VALUE; Long needs none, because a value with
                  // a fractional part is always below 2^52.
                  //
                  // Accepted consequence: a fractional number passed to a type
                  // declaring both an integral overload -- foo(int) or foo(long)
                  // -- and foo(String) now reports "Multiple applicable
                  // overloads" instead of quietly binding to foo(String) through
                  // the Number -> String mapping above, because both mappings
                  // land on this same final tier and neither is more specific.
                  // (A foo(float)/foo(String) pair is unaffected: float resolves
                  // a tier earlier.) Only index-or-name accessors have that
                  // shape (XNode.getChild, XSelection.getType, ...), where a
                  // fractional argument is meaningless either way.
                  //
                  // Short and Byte are deliberately omitted: every short/byte
                  // parameter in our API sits beside a double one and so is
                  // already resolved several tiers earlier, and each extra target
                  // type only widens the collision above.
                  .targetTypeMapping(Double.class, Integer.class,
                                     d -> isFractional(d) && fitsInInt(d),
                                     Double::intValue,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(Double.class, Long.class,
                                     ScriptHostAccess::isFractional,
                                     Double::longValue,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // Rhino parity: a script string bound to a numeric parameter was
                  // coerced via ScriptRuntime.toNumber (Math.pow('2','3') == 8), an
                  // array or plain object bound to a String parameter via
                  // ScriptRuntime.toString, and an array bound to a Collection
                  // parameter converted to a list. GraalJS refuses all of these on
                  // the raw host path (host object, Java.type static, constructor),
                  // which ScriptFunction.coerce does not cover. Shares
                  // JavaClassProxy.toNumber and ScriptFunction.toStringValue. (Bug #81889)
                  //
                  // All at LOWEST except Collection, so an exact or wider overload
                  // (o(String) / o(int) / o(Object)) still wins. A string converts
                  // only when it matches the numeric-literal grammar of
                  // JavaClassProxy.toNumber (#75807: hex or decimal; blank, 'abc',
                  // NaN/Infinity and Java-only forms like '12f' stay refused, one
                  // rule for constructors and methods), and to int/long only when
                  // also a finite integral value in range, so a
                  // fractional or non-numeric string still prefers a double overload
                  // and otherwise stays refused rather than truncating or clamping.
                  // Short and Byte follow the int/long rule (whole number in range).
                  // Float converts only a string whose parsed double value a float
                  // holds unchanged: any string would make the float overload the more
                  // specific one and hijack Math.abs('-3.7') and the
                  // Color(int,int,int) vs Color(float,float,float) choice. Even so,
                  // for an exactly representable string such as '1.5' the float
                  // overload of a float/double pair wins (Math.ulp('1.5') equals
                  // Math.ulp(1.5), the same as the number path); an inexact string
                  // ('0.1') stays refused for a float-only parameter, which Rhino
                  // rounded.
                  //
                  // Accepted consequence, same as the Number -> Boolean mapping
                  // above: a numeric-looking string argument to a type declaring
                  // both a boolean and an int/long (or a whole-number float)
                  // overload of the same arity now reports "Multiple applicable
                  // overloads" instead of binding the boolean one, because both
                  // land on this final tier.
                  //
                  // #82093: Short, Byte and Float strings stay LOWEST too. A higher
                  // tier would let them beat an Object overload (String.valueOf('1.50')
                  // would bind valueOf(float) and return "1.5"). Consequence, the same
                  // as boolean|int above: m(boolean|short)('5') and
                  // m(boolean|float)('1.5') report "Multiple applicable overloads"
                  // (Rhino bound short / float, main bound boolean).
                  .targetTypeMapping(String.class, Double.class,
                                     str -> str != null
                                        && JavaClassProxy.toNumber(str) != null,
                                     str -> JavaClassProxy.toNumber(str).doubleValue(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(String.class, Integer.class,
                                     str -> str != null
                                        && integralString(str, Integer.MIN_VALUE,
                                                          Integer.MAX_VALUE),
                                     str -> JavaClassProxy.toNumber(str).intValue(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(String.class, Long.class,
                                     str -> str != null
                                        && integralString(str, -0x1p53, 0x1p53),
                                     str -> JavaClassProxy.toNumber(str).longValue(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(String.class, Short.class,
                                     str -> str != null
                                        && integralString(str, Short.MIN_VALUE,
                                                          Short.MAX_VALUE),
                                     str -> JavaClassProxy.toNumber(str).shortValue(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(String.class, Byte.class,
                                     str -> str != null
                                        && integralString(str, Byte.MIN_VALUE,
                                                          Byte.MAX_VALUE),
                                     str -> JavaClassProxy.toNumber(str).byteValue(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(String.class, Float.class,
                                     str -> str != null && exactFloatString(str),
                                     str -> JavaClassProxy.toNumber(str).floatValue(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // Rhino parity: a font name string was converted to the java.awt.Font that
                  // a setter declares, so chart scripts assign a font as
                  // textSpec.font = 'Arial-BOLD-12' (name-style-size, as StyleFont.decode
                  // reads it). GraalJS refuses it ("no applicable overload found ...
                  // setFont ... Arial-PLAIN-12 (TruffleString)"), which stopped the script
                  // at its first font and left out every form that followed it.
                  .targetTypeMapping(String.class, java.awt.Font.class,
                                     str -> str != null && !str.isEmpty(),
                                     inetsoft.report.StyleFont::decode,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // Rhino parity: a number was read as the RGB value of the java.awt.Color
                  // a setter declares, textSpec.color = 0xa0a0a0 or elem.setColor(0xff0000).
                  // A whole number from 0 to 0xFFFFFF only, the alpha is not read from it.
                  .targetTypeMapping(Number.class, java.awt.Color.class,
                                     n -> n != null && n.doubleValue() == Math.floor(n.doubleValue())
                                        && n.doubleValue() >= 0 && n.doubleValue() <= 0xFFFFFF,
                                     n -> new java.awt.Color(n.intValue()),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // #82139: a number or a string is deliberately NOT converted to a
                  // java.util.Date parameter; pass new Date(n) or a JS Date. GraalJS
                  // host instanceof shares the conversion path, so a Number -> Date
                  // mapping would make 0 instanceof java.util.Date true. 13.8 returned
                  // 0 for new TimeScale(date, 45000), which appears to be the same
                  // String... fields fallback (not verified on Rhino); use new Date(45000).
                  //
                  // a JS or host Date has the JS toString text (Rhino did the same);
                  // only a String parameter, Object/Date/Instant overloads still win.
                  // LOWEST, not LOW: the Date -> Instant conversion sits on the LOW
                  // tier, so at LOW a (String|Instant) pair would turn ambiguous.
                  // The cost is the boolean collision above: a Date given to a
                  // (boolean|String) pair, e.g. Boolean.valueOf(new Date(0)), now
                  // reports "Multiple applicable overloads" (main bound the boolean
                  // one, Rhino the String one).
                  .targetTypeMapping(Value.class, String.class,
                                     v -> v != null && v.isDate()
                                        && v.hasMember("toString"),
                                     v -> v.getMember("toString").execute().asString(),
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(Value.class, String.class,
                                     v -> v != null && v.hasArrayElements() && !v.isHostObject(),
                                     ScriptHostAccess::joinArray,
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  // only a plain JS object: a Date, RegExp, Map, host object,
                  // function or proxy has its own string form and stays refused
                  .targetTypeMapping(Value.class, String.class,
                                     v -> v != null && !v.isNull() && v.hasMembers()
                                        && !v.hasArrayElements() && !v.isHostObject()
                                        && !v.isProxyObject() && !v.canExecute()
                                        && !v.isDate() && !v.isException()
                                        && v.getMetaObject() != null
                                        && "Object".equals(
                                           v.getMetaObject().getMetaSimpleName()),
                                     v -> "[object Object]",
                                     HostAccess.TargetMappingPrecedence.LOWEST)
                  .targetTypeMapping(Value.class, Collection.class,
                                     v -> v != null && v.hasArrayElements(),
                                     v -> v.as(List.class),
                                     HostAccess.TargetMappingPrecedence.LOW);

               // Bug #77521: classFilter() is consulted only when a script looks a
               // class up by name. A Class value an allowed API returns (or an
               // instance of the class) gives a script the class's public members,
               // statics and constructors, with no name check. So every class
               // refused by exact name is also denied here by type.
               denyBlockedClasses(denies);

               // A graph object a script holds is a HostBeanProxy (a ProxyObject),
               // which GraalJS cannot convert to its Java type on its own, so it
               // failed every hand-off whose receiver is not itself a
               // HostBeanProxy: `new StackTextFrame(elem, "Quantity")` reported
               // "Invalid argument when instantiating ... [HostBeanProxy,
               // TruffleString]", and likewise for Java.type construction, static
               // methods, instance methods of plain host objects, varargs and
               // arrays. Map a wrapper back to its target wherever a parameter is
               // declared as exactly one of the wrapped types. (#76969)
               //
               // Deliberately no mapping to Object or any other supertype: an
               // Object parameter must keep receiving GraalJS's polyglot view of
               // the wrapper, so an element stored in a Java collection comes back
               // to the script as the same wrapper (=== and bean access intact).
               for(Class<?> type : HostBeanProxy.WRAPPED_TYPES) {
                  addUnwrapMapping(builder, type);
               }

               deniedTypes = denies.types();
               hostAccess = builder.build();
            }
         }
      }

      return hostAccess;
   }

   /**
    * Returns a predicate that gates Java.type(...) class lookups (and the
    * compatibility-shim package-root navigation, which resolves leaf classes
    * through the same filter).
    *
    * <p>Delegates to {@link #isVisibleToScripts}, a faithful port of the proven
    * {@code SecureClassShutter.visibleToScripts} precedence from the main-branch
    * Rhino baseline. Reads the {@code script.java.allowed.classes},
    * {@code javascript.java.packages} and {@code javascript.java.com_org}
    * properties once when the filter is built. The extra class names given by
    * {@code script.java.allowed.classes} are additive only: they are consulted
    * after the deny lists, so they cannot re-enable a class named by
    * {@code BLOCKED_PACKAGES} or {@code BLOCKED_CLASSES}.
    * Dangerous classes (System/Runtime/Class/ClassLoader, threading,
    * inetsoft.report.internal.license.*, engine internals) are NOT on any allow
    * path, so they stay blocked.
    *
    * <p>The returned predicate reads {@link FormulaContext#isRestricted()} on every
    * test. While a script runs restricted (end-user script surfaces), the
    * {@code com.*}/{@code org.*} allowance and the {@code script.java.allowed.classes}
    * grant do not apply; only {@code javascript.java.packages} still grants
    * packages, which mirrors the restricted package roots of the Rhino engine. GraalJS keeps the classes a
    * context has already found, so a lookup is not always tested again;
    * {@link #installTypeLookupCheck} closes that gap for {@code Java.type}.
    * (Bug #77396)
    */
   public static Predicate<String> classFilter() {
      // optional SreeEnv extension (off by default): comma-separated extra FQCNs
      String extraProp = null;

      try {
         extraProp = SreeEnv.getProperty("script.java.allowed.classes");
      }
      catch(Exception ignore) {
         // SreeEnv may be unavailable outside of a full server context
      }

      final Set<String> extra = parseExtra(extraProp);

      // custom package whitelist + com/org toggle, read once when the filter is
      // built (mirrors JavaScriptEngine.initScope / SecureClassShutter).
      String[] customPkgs;
      boolean comOrg;

      try {
         String customPkgProp = SreeEnv.getProperty("javascript.java.packages", "");
         customPkgs = customPkgProp.isEmpty() ? new String[0] : customPkgProp.split(",");
         // Bug #77466: off unless an operator turns it on. Any class under com./org.
         // on the server class path would otherwise be visible, including library
         // helpers that reach classes and members the filter refuses
         comOrg = "true".equalsIgnoreCase(
            SreeEnv.getProperty("javascript.java.com_org", "false").trim());
      }
      catch(Exception ignore) {
         customPkgs = new String[0];
         comOrg = false;
      }

      final String[] customPkgsF = customPkgs;
      final boolean comOrgF = comOrg;

      return classFilter(extra, customPkgsF, comOrgF);
   }

   /**
    * Denies, by type, every class of {@link #BLOCKED_CLASSES} on the class path, so
    * the name block holds for a class value or an instance a script gets from an
    * allowed API. A name that doesn't load (e.g. a class removed from the JDK) is
    * skipped. (Bug #77521)
    */
   private static void denyBlockedClasses(TypeDenies denies) {
      for(String name : BLOCKED_CLASSES) {
         Class<?> type;

         try {
            type = Class.forName(name, false, ScriptHostAccess.class.getClassLoader());
         }
         catch(ClassNotFoundException | LinkageError ignore) {
            continue;
         }

         denies.deny(type);
      }
   }

   /**
    * Whether {@link #hostAccess()} denies a class by type, with the semantics Graal
    * uses for a member declared by the class: a type denied with its subclasses
    * covers every class assignable to it, and a type denied without them (such as
    * {@code java.lang.Object}) covers that exact class only. A constructor of a
    * class this returns true for is refused to {@code new (Java.type(name))()}, and
    * a static field it declares is not readable from a script. (Bug #78064)
    *
    * @param type the class to check.
    *
    * @return {@code true} if script access to the members the class declares is
    *         denied.
    */
   public static boolean isTypeDenied(Class<?> type) {
      hostAccess();

      for(Map.Entry<Class<?>, Boolean> entry : deniedTypes.entrySet()) {
         Class<?> denied = entry.getKey();

         if(entry.getValue() ? denied.isAssignableFrom(type) : denied == type) {
            return true;
         }
      }

      return false;
   }

   /** The type denies of {@link #hostAccess()}, type -> includeSubclasses, for tests. */
   static Map<Class<?>, Boolean> deniedTypes() {
      hostAccess();
      return deniedTypes;
   }

   /** The classes refused by exact name, for tests. */
   static Set<String> blockedClasses() {
      return BLOCKED_CLASSES;
   }

   /**
    * Whether a class value may be handed to a script: when the class filter would
    * admit the class by name. A primitive type is not a class and is always
    * allowed, as in {@code Java.type}. (Bug #77521)
    */
   static boolean isClassValueVisible(Class<?> type, Predicate<String> filter) {
      while(type.isArray()) {
         type = type.getComponentType();
      }

      return type.isPrimitive() || filter.test(type.getName());
   }

   /**
    * Loads a class named by a script for a helper that turns a script-supplied class
    * name into a class or an instance. The name is checked against
    * {@link #classFilter()} first, and the class is loaded without being initialized,
    * so no code of a class the filter refuses runs. (Bug #77421)
    *
    * <p>A class whose members {@link #hostAccess()} denies by type is refused too,
    * so a helper cannot construct a class whose constructor
    * {@code new (Java.type(name))()} is refused. That includes
    * {@code java.lang.Object}, whose exact type is denied. (Bug #78064)
    *
    * @param name   the fully qualified class name.
    * @param loader the class loader to load the class from.
    *
    * @return the loaded, uninitialized class.
    *
    * @throws SecurityException      if the class filter refuses the name, or the
    *                                host access denies the class by type.
    * @throws ClassNotFoundException if the class could not be found.
    */
   public static Class<?> loadScriptVisibleClass(String name, ClassLoader loader)
      throws ClassNotFoundException
   {
      if(!classFilter().test(name)) {
         throw new SecurityException("Class " + name + " is not allowed in scripts");
      }

      Class<?> type = Class.forName(name, false, loader);

      if(isTypeDenied(type)) {
         throw new SecurityException("Class " + name + " is not allowed in scripts");
      }

      return type;
   }

   /**
    * Package-private overload taking the already-parsed property values, so tests
    * can exercise the allow/deny precedence without a SreeEnv context.
    */
   static Predicate<String> classFilter(Set<String> extra, String[] customPkgs,
                                        boolean comOrg)
   {
      // invariant: no unrestricted script may share a Context with restricted surfaces,
      // since a host type it leaves in a global bypasses this filter (bug #77396)
      // a restricted script gets no com/org or extra classes, only the packages an
      // administrator listed in javascript.java.packages, as in Rhino (bug #77396)
      return fqcn -> FormulaContext.isRestricted() ?
         isVisibleToScripts(fqcn, Set.of(), customPkgs, false) :
         isVisibleToScripts(fqcn, extra, customPkgs, comOrg);
   }

   /**
    * Makes {@code Java.type} and {@code Java.to} test a class name against the
    * class filter on every call. GraalJS tests the filter given to
    * {@code allowHostClassLookup} only the first time a context looks up a class
    * and keeps the class after that, so without this check a class found by an
    * unrestricted script would stay reachable from a restricted script that runs
    * later in the same context. The original functions are kept only in a
    * closure, so a script cannot reach them. (Bug #77396)
    *
    * @param context the context to install the check in, before any script runs.
    * @param filter  the class filter the context was built with.
    */
   public static void installTypeLookupCheck(Context context, Predicate<String> filter) {
      Value install = context.eval(Source.create("js", TYPE_LOOKUP_CHECK_JS));
      install.execute((ProxyExecutable) args -> args.length > 0 && args[0].isString() &&
                         isTypeNameAllowed(args[0].asString(), filter),
                      (ProxyExecutable) args -> args.length > 0 && args[0].isString()
                         ? guardedStaticMembers(args[0].asString()) : null,
                      (ProxyExecutable) args -> guardedHostOps(args[0].asString(), args[1]));
   }

   /**
    * The operations of a guarded class's stand-in, as a function the stand-in code calls:
    * inv(op, member, args...) with op 0 = invoke a static method, 1 = read a
    * static field or nested type, 2 = construct, 3 = instanceof. Only the members
    * {@link #guardedStaticMembers} lists are served. The host class is looked up here
    * and held only by the returned function. (Bug #79860)
    */
   private static ProxyExecutable guardedHostOps(String name, Value javaType) {
      Value host = javaType.execute(name);
      Set<String> allowed = new HashSet<>(Arrays.asList(guardedStaticMembers(name)));

      return args -> {
         int op = args[0].asInt();
         int count = args.length - 2;
         String member = args[1].isString() ? args[1].asString() : "";

         Object[] params = new Object[count];

         for(int i = 0; i < count; i++) {
            params[i] = args[2 + i];
         }

         switch(op) {
         case 0:
            if(allowed.contains("m:" + member)) {
               return host.invokeMember(member, params);
            }

            break;
         case 1:
            if(allowed.contains("f:" + member)) {
               return host.getMember(member);
            }

            break;
         case 2:
            try {
               return host.newInstance(params);
            }
            catch(UnsupportedOperationException ex) {
               // an abstract class or a type deny: a proxy function must not leave with a
               // UOE (Truffle's -ea interop assertions turn it into an AssertionError), #77919
               throw new IllegalStateException(
                  "instantiate on " + name + " failed due to: Message not supported.");
            }
         case 3:
            // only a host object can be an instance: null, undefined, primitives and
            // script objects are not, whatever the meta-object test says for them
            return count > 0 && args[2].isHostObject() && host.isMetaInstance(args[2]);
         default:
         }

         throw new IllegalArgumentException("Unsupported member: " + member);
      };
   }

   /**
    * For a class that declares or inherits a JVM-wide default setter
    * ({@code TimeZone.setDefault}, {@code Locale.setDefault}), a mutator that changes
    * the default for every user, the static members a script may use, as "m:name" for
    * a method and "f:name" for a field or nested type; null for any other class.
    * Graal 24.1.2 cannot deny a single member, and these classes are needed for their
    * instances, so {@code Java.type} hands out a stand-in with these members only.
    * The host class is reachable from a script only through that stand-in, so every
    * route (detached reference, bracket access, {@code with}, the legacy shim,
    * {@code importClass}, a subclass's inherited static) sees the same members.
    * (Bug #79860)
    */
   private static String[] guardedStaticMembers(String name) {
      Class<?> cls = LegacyJavaShim.tryLoad(name);

      if(cls == null || !java.util.TimeZone.class.isAssignableFrom(cls) &&
         !java.util.Locale.class.isAssignableFrom(cls))
      {
         return null;
      }

      Set<String> members = new TreeSet<>();

      for(java.lang.reflect.Method method : cls.getMethods()) {
         if(java.lang.reflect.Modifier.isStatic(method.getModifiers()) &&
            !"setDefault".equals(method.getName()))
         {
            members.add("m:" + method.getName());
         }
      }

      for(java.lang.reflect.Field field : cls.getFields()) {
         if(java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
            members.add("f:" + field.getName());
         }
      }

      for(Class<?> nested : cls.getClasses()) {
         members.add("f:" + nested.getSimpleName());
      }

      return members.toArray(new String[0]);
   }

   /**
    * Whether a type name given to Java.type or Java.to passes the class filter. An
    * array type name ("x.Y[]") tests its element type, and a primitive type is not
    * a class, as in the GraalJS lookup itself.
    */
   private static boolean isTypeNameAllowed(String name, Predicate<String> filter) {
      while(name.endsWith("[]")) {
         name = name.substring(0, name.length() - 2);
      }

      return PRIMITIVE_TYPES.contains(name) || filter.test(name);
   }

   /**
    * Faithful port of the proven {@code SecureClassShutter.visibleToScripts}
    * precedence (the main-branch Rhino baseline). Restores the broad package
    * allow-list (java.awt/text/util, com/org, custom packages, java.sql under a
    * FORM license, the basic java.lang/util/math/text class families) that the
    * initial GraalJS cutover narrowed away — e.g. {@code java.awt.Color}. The
    * dangerous deny-lists (threading, reflection, IO, net, process, engine
    * internals) are unchanged, so the sandbox boundary is preserved. (#75423)
    */
   private static boolean isVisibleToScripts(String fqcn, Set<String> extra,
                                             String[] customPkgs, boolean comOrg)
   {
      if(fqcn == null || fqcn.isEmpty()) {
         return false;
      }

      // java.sql is permitted only when form (data write-back) is enabled (matches main).
      if(fqcn.startsWith("java.sql") && isFormEnabled()) {
         return true;
      }

      // exact allow wins: curated classes (audited, and deliberately allowed to
      // override the package deny), primitive arrays, jdk proxies.
      if(ALLOWED_CLASSES.contains(fqcn) ||
         isPrimitiveArrayType(fqcn) || fqcn.startsWith("jdk.proxy"))
      {
         return true;
      }

      // deny: blocked packages, then blocked classes. Checked BEFORE the
      // operator-supplied extras so script.java.allowed.classes cannot re-enable
      // a class the sandbox blocks.
      for(String blockedPkg : BLOCKED_PACKAGES) {
         // Match exact package ("java.io") or sub-package/class ("java.io.File").
         // The "sun." entry already contains a trailing dot, so handle both styles.
         if(fqcn.equals(blockedPkg) ||
            fqcn.startsWith(blockedPkg.endsWith(".") ? blockedPkg : blockedPkg + "."))
         {
            return false;
         }
      }

      if(BLOCKED_CLASSES.contains(fqcn)) {
         return false;
      }

      // operator-supplied extras (script.java.allowed.classes): additive only, so
      // this runs after the deny checks above and cannot cross them.
      if(extra.contains(fqcn)) {
         return true;
      }

      // arrays of an allowed object type.
      if(isAllowedObjectArray(fqcn, extra, customPkgs, comOrg)) {
         return true;
      }

      // basic JDK class families (restrictive whitelists, ported from main).
      if(fqcn.startsWith("java.lang.") && !fqcn.contains("$")) {
         return isBasicJavaLangClass(fqcn);
      }

      if(fqcn.startsWith("java.util.") && !fqcn.contains("concurrent")) {
         return isBasicUtilClass(fqcn);
      }

      if(fqcn.startsWith("java.math.")) {
         return isBasicMathClass(fqcn);
      }

      if(fqcn.startsWith("java.text.")) {
         if(fqcn.contains("spi")) {
            return false;
         }
         return isBasicTextClass(fqcn);
      }

      // our own API prefixes.
      for(String prefix : ALLOWED_PREFIXES) {
         if(fqcn.startsWith(prefix)) {
            return true;
         }
      }

      // broad package whitelist: java.awt/text/util + custom packages + com/org.
      for(String pkg : DEFAULT_JAVA_PKGS) {
         if(fqcn.startsWith(pkg)) {
            return true;
         }
      }

      for(String pkg : customPkgs) {
         String t = pkg.trim();

         if(!t.isEmpty() && fqcn.startsWith(t)) {
            return true;
         }
      }

      if(comOrg && (fqcn.startsWith("com.") || fqcn.startsWith("org."))) {
         return true;
      }

      // default deny.
      return false;
   }

   private static boolean isFormEnabled() {
      try {
         return FormUtil.isFormEnabled();
      }
      catch(Throwable ignore) {
         // SreeEnv may be unavailable outside a full server context (tests).
         return false;
      }
   }

   private static boolean isPrimitiveArrayType(String className) {
      if(PRIMITIVE_ARRAY_SIGNATURES.contains(className)) {
         return true;
      }

      int dimension = 0;

      while(dimension < className.length() && className.charAt(dimension) == '[') {
         dimension++;
      }

      // multidimensional primitive array (e.g. "[[I").
      if(dimension > 0 && className.length() == dimension + 1) {
         return PRIMITIVE_ARRAY_SIGNATURES.contains(className.substring(dimension));
      }

      return false;
   }

   private static boolean isAllowedObjectArray(String className, Set<String> extra,
                                               String[] customPkgs, boolean comOrg)
   {
      String componentType = className;
      boolean objArray = false;

      while(componentType.startsWith("[")) {
         if(componentType.startsWith("[L")) {
            componentType = componentType.substring(2);

            if(!componentType.endsWith(";")) {
               break;
            }

            objArray = true;
            componentType = componentType.substring(0, componentType.length() - 1);

            return objArray && isVisibleToScripts(componentType, extra, customPkgs, comOrg);
         }

         componentType = componentType.substring(1);
      }

      return false;
   }

   private static boolean isBasicJavaLangClass(String className) {
      return className.matches("java\\.lang\\.(String|Integer|Long|Double|Float|Boolean|Character|Byte|Short|Number|Object|Math|StrictMath|StringBuilder|StringBuffer|Enum|Comparable|Iterable|CharSequence|Appendable|Readable|AutoCloseable|Exception|RuntimeException|Error|Throwable)");
   }

   private static boolean isBasicUtilClass(String className) {
      return !className.contains("concurrent") &&
         !className.contains("spi") &&
         !className.contains("logging") &&
         !className.contains("prefs") &&
         !className.contains("jar") &&
         !className.contains("zip") &&
         !className.contains("ServiceLoader");
   }

   private static boolean isBasicMathClass(String className) {
      return className.matches("java\\.math\\.(BigDecimal|BigInteger|MathContext|RoundingMode)");
   }

   private static boolean isBasicTextClass(String className) {
      return className.matches("java\\.text\\.(DateFormat|SimpleDateFormat|NumberFormat|DecimalFormat|MessageFormat|FieldPosition|ParsePosition|Format|Collator|BreakIterator|Normalizer|AttributedString|AttributedCharacterIterator)");
   }

   /**
    * Whether a script number needs the Rhino-parity narrowing declared in
    * {@link #hostAccess()}: a finite value that has a fractional part. A whole
    * number is excluded because the existing {@code Double -> Integer} mapping
    * already handles it, and NaN/infinity are excluded deliberately -- narrowing
    * either to {@code 0} would silently hide a broken formula, so they keep
    * failing the call as they do now.
    */
   private static boolean isFractional(Double d) {
      return d != null && !d.isNaN() && !d.isInfinite() && d != Math.floor(d);
   }

   /**
    * Whether a double is inside the {@code int} range, so {@link Double#intValue}
    * narrows it rather than clamping it. A Java cast from a double past the int
    * range yields {@code Integer.MAX_VALUE}/{@code MIN_VALUE} silently, which is
    * exactly the kind of quiet corruption these mappings exist to avoid -- an
    * out-of-range value must fail the call instead.
    *
    * <p>At the positive edge this rejects a hair more than it strictly must: a
    * fractional {@code 2147483647.5} would truncate to a valid
    * {@code 2147483647}. The error is in the safe direction (a loud failure, not
    * a wrong number), so the bound is left simple.
    */
   private static boolean fitsInInt(double d) {
      return d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE;
   }

   /**
    * Whether a string is a finite whole number inside [min, max] under Rhino
    * ToNumber (blank is 0), so narrowing to int/long loses nothing. (#81889)
    */
   private static boolean integralString(String str, double min, double max) {
      Number n = JavaClassProxy.toNumber(str);

      if(n == null) {
         return false;
      }

      double d = n.doubleValue();
      return !Double.isNaN(d) && !Double.isInfinite(d) && d == Math.rint(d)
         && d >= min && d <= max;
   }

   /** Whether a numeric string parses to a finite double that a float holds unchanged. */
   private static boolean exactFloatString(String str) {
      Number n = JavaClassProxy.toNumber(str);

      if(n == null) {
         return false;
      }

      double d = n.doubleValue();
      return !Double.isNaN(d) && !Double.isInfinite(d) && d == (double) (float) d;
   }

   /**
    * Rhino Array.prototype.toString: elements joined with commas, null/undefined
    * empty, nested arrays flattened the same way. (#81889)
    */
   private static String joinArray(Value arr) {
      StringBuilder sb = new StringBuilder();

      for(long i = 0; i < arr.getArraySize(); i++) {
         if(i > 0) {
            sb.append(',');
         }

         Value e = arr.getArrayElement(i);

         if(e.isNull()) {
            continue;
         }

         if(e.hasArrayElements()) {
            sb.append(joinArray(e));
         }
         else if(e.isString()) {
            sb.append(e.asString());
         }
         else if(e.isNumber()) {
            sb.append(ScriptFunction.toStringValue(e.as(Number.class)));
         }
         else {
            sb.append(e.toString());
         }
      }

      return sb.toString();
   }

   /**
    * Declares the conversion of a {@link HostBeanProxy} wrapper back to its target
    * for a parameter declared as exactly {@code type}. The predicate also checks
    * the target's type, so e.g. a wrapped {@code EGraph} is never offered to a
    * {@code GraphElement} parameter. (#76969)
    */
   private static <T> void addUnwrapMapping(HostAccess.Builder builder, Class<T> type) {
      builder.targetTypeMapping(Value.class, type,
                                v -> type.isInstance(HostBeanProxy.unwrap(v)),
                                v -> type.cast(HostBeanProxy.unwrap(v)));
   }

   private static Set<String> parseExtra(String prop) {
      if(prop == null || prop.isBlank()) {
         return Set.of();
      }

      Set<String> s = new HashSet<>();

      for(String part : prop.split(",")) {
         String t = part.trim();

         if(!t.isEmpty()) {
            s.add(t);
         }
      }

      return s;
   }

   /**
    * Registers the type denies of {@link #hostAccess()} on its builder and records
    * each one for {@link #isTypeDenied}. Like {@code HostAccess.Builder}, it keeps
    * one entry per type, and the last call for a type wins. (Bug #78064)
    */
   private static final class TypeDenies {
      TypeDenies(HostAccess.Builder builder) {
         this.builder = builder;
      }

      TypeDenies deny(Class<?> type) {
         return deny(type, true);
      }

      TypeDenies deny(Class<?> type, boolean includeSubclasses) {
         builder.denyAccess(type, includeSubclasses);
         types.put(type, includeSubclasses);
         return this;
      }

      Map<Class<?>, Boolean> types() {
         return Collections.unmodifiableMap(types);
      }

      private final HostAccess.Builder builder;
      private final Map<Class<?>, Boolean> types = new LinkedHashMap<>();
   }
}
