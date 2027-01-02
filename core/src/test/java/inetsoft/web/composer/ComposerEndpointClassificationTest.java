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

import inetsoft.web.security.ComposerAccessAspect;
import inetsoft.web.security.RequiresComposerAccess;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.junit.jupiter.api.*;
import org.junit.platform.commons.support.ReflectionSupport;
import org.springframework.aop.aspectj.AspectJExpressionPointcut;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every request handler of the dashboard composer either requires composer access
 * ({@link RequiresComposerAccess}) or is listed here with the client that sends the request
 * without that access. A new handler fails until its author decides.
 *
 * <p>The scan covers the package {@code inetsoft.web.composer} and its subpackages, whatever the
 * path of the mapping is. Left out are {@code ws}, {@code script} and {@code tablestyle}: their
 * handlers work on an open worksheet or on a script or table style, which have their own
 * permissions, and not on an open dashboard.
 */
@Tag("core")
class ComposerEndpointClassificationTest {
   private static final String PACKAGE = "inetsoft.web.composer";
   private static final List<String> NOT_DASHBOARD =
      List.of(PACKAGE + ".ws.", PACKAGE + ".script.", PACKAGE + ".tablestyle.");

   private static final Map<String, String> OPEN = new TreeMap<>();
   private static final Map<String, Boolean> HANDLERS = new TreeMap<>();
   private static final List<String> NOT_PROXYABLE = new ArrayList<>();

   static {
      open("any page: help links and script pane settings",
           "GET /api/composer/viewsheet/help-url",
           "GET /api/composer/viewsheet/script-cursor-top",
           "GET /api/composer/viewsheet/script-help-url");
      open("composer shell: asset tree and devices, no open dashboard, also for worksheet-only users",
           "GET /api/composer/customMessage",
           "GET /api/composer/databaseDataSources",
           "GET /api/composer/tabularDataSourceTypes",
           "GET /api/composer/viewsheet/checkDependChanged",
           "GET /api/composer/viewsheet/recycleAutoSave",
           "POST /api/composer/asset-tree/add-folder",
           "POST /api/composer/asset-tree/change-asset",
           "POST /api/composer/asset-tree/remove-asset",
           "POST /api/composer/asset-tree/remove-asset/check-open-sheets",
           "POST /api/composer/asset-tree/rename-asset",
           "POST /api/composer/asset-tree/rename-asset/check-open-sheets",
           "POST /api/composer/asset_tree",
           "POST /api/composer/asset_tree/check-recent-assets",
           "POST /api/composer/device/delete",
           "POST /api/composer/device/edit",
           "POST /api/composer/device/new");
      open("composer shell: database table preview, also for worksheet-only users",
           "GET /api/composer/table-preview");
      open("worksheet composer: Insert tab search, also for worksheet-only users",
           "POST /api/composer/ws/insert/search");
      open("composer: the handler itself checks composer access",
           "MESSAGE /composer/viewsheet/new",
           "MESSAGE /composer/viewsheet/preview",
           "MESSAGE /composer/viewsheet/preview/refresh",
           "MESSAGE /composer/viewsheet/refresh",
           "MESSAGE /composer/viewsheet/save");
      open("every client: change notifications",
           "SUBSCRIBE /asset-changed",
           "SUBSCRIBE /dependency-changed");
      open("portal data model: auto-drill editor",
           "GET /api/composer/vs/hyperlink-dialog-model/tree");
      open("portal: asks whether the user may open the composer",
           "GET /api/composerAccessCheck");
      open("portal: start page",
           "GET /api/composer/wizard/status",
           "POST /api/composer/wizard/status");
      open("server-issued: checkmv is replayed by the viewer from a confirm message",
           "MESSAGE /composer/viewsheet/checkmv");
      open("table style editor: preview, no dashboard",
           "GET /composer/vs/table-view-style-pane/preview/{style}/{isStyle}");
      open("viewer Format pane",
           "MESSAGE /composer/viewsheet/format",
           "MESSAGE /composer/viewsheet/getFormat");
      open("viewer Format pane: presenter",
           "DELETE /api/composer/vs/image-preview-pane/delete/{name}/{runtimeId}",
           "GET /api/composer/vs/presenter-property-dialog-model/{objectId}/{row}/{col}/{presenter}/{layout}/{layoutRegion}/**",
           "GET /api/image/composer/vs/image-preview-pane/image/{name}/{type}/**",
           "GET /composer/vs/presenter",
           "MESSAGE /composer/vs/presenter-property-dialog-model/{objectId}/{row}/{col}/{layout}/{layoutRegion}",
           "POST /api/composer/vs/image-preview-pane/upload/**");
      open("viewer ad hoc edit: Console",
           "GET /api/composer/console-dialog/get-message-levels/**",
           "POST /api/composer/console-dialog/save-message-levels/**");
      open("viewer ad hoc edit: Reset Table Layout",
           "MESSAGE /composer/viewsheet/table/resetTableLayout");
      open("viewer ad hoc edit: data source login",
           "POST /api/composer/asset_tree/set-connection-variables",
           "POST /api/vs/bindingtree/getConnectionParameters");
      open("viewer ad hoc edit: preview pane of the object wizard",
           "MESSAGE /composer/viewsheet/currentSelection/titleRatio/{ratio}",
           "MESSAGE /composer/viewsheet/objects/changeTitle",
           "MESSAGE /composer/viewsheet/selectionList/changeColCount/{count}",
           "MESSAGE /composer/viewsheet/selectionList/updateCellHeight/",
           "MESSAGE /composer/viewsheet/selectionList/updateMeasureSize/",
           "MESSAGE /composer/viewsheet/table/changeColumnTitle/{row}/{col}");
      open("viewer chart and crosstab: Date Comparison",
           "GET /api/composer/vs/date-comparison-dialog-model/{objectId}/**",
           "GET /api/composer/vs/date-comparison-model/{objectId}/**",
           "MESSAGE /composer/vs/date-comparison-dialog-model/clear/{assemblyName}",
           "MESSAGE /composer/vs/date-comparison-dialog-model/{assemblyName}");
      open("viewer chart and crosstab: Group, Rename, Ungroup",
           "MESSAGE /composer/viewsheet/groupFields",
           "POST /api/composer/viewsheet/groupFields/checkDuplicates/**");
      open("viewer chart and range slider Properties: script check",
           "POST /api/composer/vs/check-script/**");
      open("viewer chart: Axis, Legend and Title Properties",
           "GET /api/composer/vs/axis-property-dialog-model/{objectId}/**",
           "GET /api/composer/vs/legend-format-dialog-model/{objectId}/**",
           "GET /api/composer/vs/title-format-dialog-model/{objectId}/**",
           "MESSAGE /composer/vs/axis-property-dialog-model/{objectId}/{axisType}/{index}/{field}",
           "MESSAGE /composer/vs/legend-format-dialog-model/{objectId}/{index}",
           "MESSAGE /composer/vs/title-format-dialog-model/{objectId}/{axisType}");
      open("viewer chart and table Properties: rich title and footer editor",
           "GET /api/composer/vs/rich-title/comparison/{objectId}/**",
           "GET /api/composer/vs/rich-title/footer-model/{objectId}/**",
           "GET /api/composer/vs/rich-title/icons",
           "GET /api/composer/vs/rich-title/model/{objectId}/**",
           "GET /api/composer/vs/rich-title/text-values/{objectId}/**",
           "GET /api/composer/vs/rich-title/tones",
           "POST /api/composer/vs/rich-title/preview/{objectId}/**");
      open("viewer ad hoc edit: double-click the chart footer",
           "MESSAGE /composer/viewsheet/objects/changeChartFooter");
      open("viewer chart: Properties",
           "GET /api/composer/vs/chart-property-dialog-model/{objectId}/**",
           "MESSAGE /composer/vs/chart-property-dialog-model/{objectId}",
           "POST /api/composer/vs/chart-property-dialog-model/checkTrap/{objectId}/**");
      open("viewer crosstab: Hide and Show Columns",
           "MESSAGE /composer/viewsheet/table/showHideColumns");
      open("viewer selection container: add and remove a filter",
           "MESSAGE /composer/viewsheet/objects/remove",
           "MESSAGE /composer/viewsheet/selectionContainer/insertChild/{name}");
      open("viewer selection container: range slider Properties",
           "GET /api/composer/vs/range-slider-property-dialog-model/{objectId}/**",
           "MESSAGE /composer/vs/range-slider-property-dialog-model/{objectId}",
           "POST /api/composer/vs/range-slider-property-dialog-model/checkTrap/{objectId}/**");
      open("viewer table: Conditions",
           "GET /api/composer/vs/vs-condition-dialog-model",
           "GET /api/composer/vs/vs-condition-dialog/date-ranges",
           "MESSAGE /composer/vs/vs-condition-dialog-model/{assemblyName}",
           "POST /api/composer/viewsheet/check-condition-trap/{runtimeId}",
           "POST /api/composer/vs/vs-condition-dialog/browse-data");
      open("viewer table: Highlight",
           "GET /api/composer/vs/highlight-dialog-model",
           "MESSAGE /composer/vs/highlight-dialog-model/{objectId}",
           "POST /api/composer/viewsheet/check-highlight-dialog-trap/{objectId}/**");
      open("viewer table: column width and row height",
           "MESSAGE /composer/viewsheet/table/changeCellSize",
           "MESSAGE /composer/viewsheet/table/changeColumnWidth",
           "MESSAGE /composer/viewsheet/table/changeRowHeight");
      open("viewer: Export",
           "GET /export/check/**",
           "GET /export/viewsheet/**",
           "GET /export/vs-chart/**",
           "GET /export/vs-table/**",
           "GET /export/worksheet/**",
           "POST /export/check/**");
      open("viewer: ad hoc Filter",
           "MESSAGE /composer/viewsheet/chart/addFilter",
           "MESSAGE /composer/viewsheet/moveAdhocFilter",
           "MESSAGE /composer/viewsheet/table/addFilter");
      open("viewer: auto-drill",
           "POST /api/get-drill-model");
      open("viewer: close, also of an embedded element",
           "MESSAGE /composer/viewsheet/close");
      open("viewer: dashboard with device or print layouts",
           "GET /api/vs/layouts/check-assembly-in-layout/{layoutName}/{assemblyName}/**");
      open("viewer: embedded table input",
           "MESSAGE /composer/viewsheet/table/changeCellText");
      open("viewer: slider and spinner",
           "MESSAGE /composer/viewsheet/vsSlider/changeValue",
           "MESSAGE /composer/viewsheet/vsSpinner/changeValue");
   }

   @BeforeAll
   static void scan() throws Exception {
      AspectJExpressionPointcut gate = new AspectJExpressionPointcut();
      gate.setExpression(ComposerAccessAspect.class
         .getMethod("authorize", ProceedingJoinPoint.class).getAnnotation(Around.class).value());

      for(Class<?> type : ReflectionSupport.findAllClassesInPackage(
         PACKAGE, ComposerEndpointClassificationTest::isScanned, name -> true))
      {
         Map<Method, Set<String>> mappings = MethodIntrospector.selectMethods(
            type, (MethodIntrospector.MetadataLookup<Set<String>>) m -> getMappings(type, m));

         mappings.forEach((method, keys) -> {
            boolean gated = gate.matches(method, type);
            keys.forEach(key -> HANDLERS.merge(key, gated, Boolean::logicalAnd));

            if(gated && (Modifier.isPrivate(method.getModifiers()) ||
               Modifier.isFinal(method.getModifiers()) || Modifier.isFinal(type.getModifiers())))
            {
               NOT_PROXYABLE.add(type.getName() + "." + method.getName());
            }
         });
      }
   }

   @Test
   void everyHandlerRequiresComposerAccessOrIsListed() {
      Set<String> unlisted = select(false);
      assertFalse(unlisted.isEmpty(), "no open handler was found, the scan is broken");
      unlisted.removeAll(OPEN.keySet());

      assertTrue(unlisted.isEmpty(),
                 "Handlers without a decision. Add @RequiresComposerAccess, or, only when the " +
                 "viewer or another client without composer access sends the request, list it " +
                 "with the reason: " + unlisted);
   }

   @Test
   void everyListedHandlerExistsAndIsOpen() {
      Set<String> stale = new TreeSet<>(OPEN.keySet());
      stale.removeAll(HANDLERS.keySet());
      assertTrue(stale.isEmpty(), "Listed handlers that no longer exist: " + stale);

      Set<String> gated = select(true);
      assertFalse(gated.isEmpty(), "no handler requires composer access, the scan is broken");
      gated.retainAll(OPEN.keySet());
      assertTrue(gated.isEmpty(), "Listed handlers that require composer access: " + gated);
   }

   @Test
   void everyHandlerThatRequiresAccessCanBeProxied() {
      assertTrue(NOT_PROXYABLE.isEmpty(),
                 "The aspect does not run for private or final handlers: " + NOT_PROXYABLE);
   }

   private static void open(String sender, String... mappings) {
      for(String mapping : mappings) {
         assertNull(OPEN.put(mapping, sender), "listed twice: " + mapping);
      }
   }

   private static Set<String> select(boolean gated) {
      Set<String> result = new TreeSet<>();
      HANDLERS.forEach((key, value) -> {
         if(value == gated) {
            result.add(key);
         }
      });
      return result;
   }

   private static boolean isScanned(Class<?> type) {
      return !type.isInterface() && !Modifier.isAbstract(type.getModifiers()) &&
         NOT_DASHBOARD.stream().noneMatch(type.getName()::startsWith) &&
         // only product classes
         type.getProtectionDomain().getCodeSource().getLocation().equals(
            ComposerAccessAspect.class.getProtectionDomain().getCodeSource().getLocation());
   }

   private static Set<String> getMappings(Class<?> type, Method method) {
      Set<String> result = new TreeSet<>();
      MessageMapping message =
         AnnotatedElementUtils.findMergedAnnotation(method, MessageMapping.class);
      SubscribeMapping subscribe =
         AnnotatedElementUtils.findMergedAnnotation(method, SubscribeMapping.class);
      RequestMapping request =
         AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);

      if(message != null || subscribe != null) {
         MessageMapping base =
            AnnotatedElementUtils.findMergedAnnotation(type, MessageMapping.class);
         String[] prefixes = base == null ? new String[0] : base.value();

         if(message != null) {
            addMappings(result, "MESSAGE", prefixes, message.value());
         }

         if(subscribe != null) {
            addMappings(result, "SUBSCRIBE", prefixes, subscribe.value());
         }
      }

      if(request != null) {
         RequestMapping base =
            AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
         String[] prefixes = base == null ? new String[0] : base.path();

         if(request.method().length == 0) {
            addMappings(result, "ANY", prefixes, request.path());
         }

         for(RequestMethod verb : request.method()) {
            addMappings(result, verb.name(), prefixes, request.path());
         }
      }

      return result.isEmpty() ? null : result;
   }

   private static void addMappings(Set<String> result, String kind, String[] prefixes,
                                   String[] paths)
   {
      for(String prefix : prefixes.length == 0 ? new String[] { "" } : prefixes) {
         for(String path : paths.length == 0 ? new String[] { "" } : paths) {
            result.add(kind + " " + ("/" + prefix + "/" + path).replaceAll("/+", "/"));
         }
      }
   }
}
