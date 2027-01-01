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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.test.*;
import inetsoft.uql.util.Identity;
import inetsoft.util.*;
import inetsoft.web.composer.model.vs.OutputColumnModel;
import inetsoft.web.composer.model.vs.SaveViewsheetDialogModel;
import inetsoft.web.composer.model.vs.TextPropertyDialogModel;
import inetsoft.web.composer.vs.controller.VSLayoutServiceProxy;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectController;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectServiceProxy;
import inetsoft.web.composer.vs.objects.event.ChangeVSObjectTextEvent;
import inetsoft.web.composer.vs.objects.event.MoveVSObjectEvent;
import inetsoft.web.security.ComposerAccessAspect;
import inetsoft.web.security.RequiresComposerAccess;
import inetsoft.web.viewsheet.*;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Real controllers behind the same auto proxies as on the server, with the real permission check
 * and the aspect that sends the loading mask and records undo states. Only the services behind the
 * controllers are mocks.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  SecurityEngineDispatchConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ComposerAccessAspectTest {
   private static final String HOST = Organization.getDefaultOrganizationID();
   private static final String ORG = "composer_access_org";
   private static final String ID = "Dashboard-1";

   @Autowired SecurityEngine securityEngine;
   @Autowired SecurityEngineOverrides overrides;

   private SecurityTestDataBuilder builder;
   private AnnotationConfigApplicationContext context;
   private final RuntimeViewsheetRef ref = mock(RuntimeViewsheetRef.class);
   private final VSLayoutServiceProxy layoutService = mock(VSLayoutServiceProxy.class);
   private final EventAspectServiceProxy eventService = mock(EventAspectServiceProxy.class);
   private final TextPropertyDialogServiceProxy textService =
      mock(TextPropertyDialogServiceProxy.class);
   private final ComposerObjectServiceProxy objectService = mock(ComposerObjectServiceProxy.class);
   private final DataOutputServiceProxy outputService = mock(DataOutputServiceProxy.class);
   private final SelectionListServiceProxy listService = mock(SelectionListServiceProxy.class);
   private final SaveViewsheetDialogServiceProxy saveService =
      mock(SaveViewsheetDialogServiceProxy.class);
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private Principal savedPrincipal;
   private Principal savedContextPrincipal;

   @BeforeAll
   void setUpAll() throws Exception {
      SecurityEngineOverrides.assertInstalled(securityEngine);
      builder = SecurityTestDataBuilder.create()
         .addOrg("Composer Access Org", ORG)
         .addUser("viewer", HOST, "password")
         .addRole("designers", HOST)
         .addUser("designer", HOST, "password")
         .addUserToRole("designer", "designers", HOST)
         .addSysAdminRole("admins", HOST)
         .addUser("composerAdmin", HOST, "password")
         .addUserToRole("composerAdmin", "admins", HOST)
         .addRole("orgDesigners", ORG)
         .addUser("orgDesigner", ORG, "password")
         .addUserToRole("orgDesigner", "orgDesigners", ORG)
         .addOrgAdminRole("orgAdmins", ORG)
         .addUser("orgAdmin", ORG, "password")
         .addUserToRole("orgAdmin", "orgAdmins", ORG)
         .addUser("orgViewer", ORG, "password")
         .grantPermission(ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS, "designers",
                          Identity.ROLE, HOST)
         .grantPermission(ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS, "orgDesigners",
                          Identity.ROLE, ORG)
         .setup();

      context = new AnnotationConfigApplicationContext();
      context.register(AopConfiguration.class);
      // not a managed bean, since destroying it would cancel its static timer
      context.getBeanFactory().registerSingleton("eventAspect", new EventAspect(
         ref, mock(CoreLifecycleService.class), mock(ViewsheetService.class), layoutService,
         eventService));
      // registered last, so only its declared order puts it first
      context.getBeanFactory().registerSingleton(
         "composerAccessAspect", new ComposerAccessAspect(securityEngine));
      context.registerBean(TextPropertyDialogController.class,
                           () -> new TextPropertyDialogController(ref, textService));
      context.registerBean(ComposerObjectController.class,
                           () -> new ComposerObjectController(ref, objectService));
      context.registerBean(DataOutputController.class,
                           () -> new DataOutputController(outputService));
      context.registerBean(SelectionListController.class,
                           () -> new SelectionListController(listService));
      context.registerBean(SaveViewsheetDialogController.class,
                           () -> new SaveViewsheetDialogController(ref, saveService));
      context.registerBean(DerivedController.class);
      context.refresh();
   }

   @AfterAll
   void tearDownAll() {
      if(context != null) {
         context.close();
      }

      overrides.clear();
      builder.teardown();
   }

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getPrincipal();
      savedContextPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);
      ThreadContext.setPrincipal(null);
      clearInvocations(layoutService, eventService, textService, objectService, outputService,
                       listService, saveService, dispatcher, ref);
      when(ref.getRuntimeId()).thenReturn(ID);
   }

   @AfterEach
   void tearDown() {
      overrides.clear();
      OrganizationContextHolder.clear();
      ThreadContext.setContextPrincipal(savedContextPrincipal);
      ThreadContext.setPrincipal(savedPrincipal);
   }

   @Test
   void requestIsRefusedWithoutComposerAccess() {
      SRPrincipal user = user("viewer", HOST);

      // annotated class
      java.lang.SecurityException ex = assertThrows(
         java.lang.SecurityException.class, () -> readText(ID, user));
      assertEquals(refusal(), ex.getMessage());
      // package-private class
      assertThrows(java.lang.SecurityException.class, () -> outputColumns(ID, user));
      // annotated method
      assertThrows(java.lang.SecurityException.class, () -> bean(ComposerObjectController.class)
         .checkAssemblyInUse(ID, new String[] { "Text1" }, user));
      verifyNoInteractions(textService, outputService, objectService);
   }

   @Test
   void messageIsRefusedWithoutSideEffects() {
      SRPrincipal user = user("viewer", HOST);

      // annotated class
      assertEquals(refusal(), assertThrows(
         AlwaysShownMessageException.class, () -> writeText(user)).getMessage());
      // annotated method
      assertThrows(AlwaysShownMessageException.class, () -> move(user));
      assertThrows(AlwaysShownMessageException.class, () ->
         bean(SaveViewsheetDialogController.class).saveViewsheet(
            new SaveViewsheetDialogModel(), "", user, dispatcher));

      // no loading mask, no undo state, no update of the dashboard
      verifyNoInteractions(textService, objectService, saveService, dispatcher, layoutService,
                           eventService);
   }

   @Test
   void userWithComposerAccessAndAdminPass() throws Exception {
      for(String name : new String[] { "designer", "composerAdmin" }) {
         SRPrincipal user = user(name, HOST);
         readText(ID, user);
         outputColumns(ID, user);
         writeText(user);
         move(user);

         verify(textService).getTextPropertyDialogModel(ID, "Text1", user);
         verify(outputService).getOutputTableColumns(ID, "Query1", user);
         verify(textService).setTextPropertyDialogModel(
            eq(ID), eq("Text1"), any(), any(), eq(user), eq(dispatcher));
         verify(objectService).moveObject(eq(ID), any(), eq(user), eq(dispatcher), any());
         // the other aspects still run
         verify(layoutService, times(2)).makeUndoable(ID, user, dispatcher, null);
      }
   }

   @Test
   void everyRequestPassesWhenSecurityIsOff() throws Exception {
      overrides.setSecurityEnabled(false);
      readText(ID, null);
      writeText(null);
      verify(textService).getTextPropertyDialogModel(ID, "Text1", null);
      verify(textService).setTextPropertyDialogModel(
         eq(ID), eq("Text1"), any(), any(), isNull(), eq(dispatcher));
   }

   @Test
   void threadUserIsCheckedWhenTheRequestHasNone() throws Exception {
      assertThrows(java.lang.SecurityException.class, () -> readText(ID, null));
      assertThrows(AlwaysShownMessageException.class, () -> writeText(null));

      ThreadContext.setContextPrincipal(user("viewer", HOST));
      assertThrows(java.lang.SecurityException.class, () -> readText(ID, null));
      verifyNoInteractions(textService);

      ThreadContext.setContextPrincipal(user("designer", HOST));
      readText(ID, null);
      verify(textService).getTextPropertyDialogModel(ID, "Text1", null);
   }

   @Test
   void inheritedHandlerIsRefused() {
      SRPrincipal user = user("viewer", HOST);
      DerivedController controller = bean(DerivedController.class);
      assertThrows(AlwaysShownMessageException.class, () -> controller.inherited(user));
      assertThrows(AlwaysShownMessageException.class, () -> controller.packagePrivate(user));
      assertDoesNotThrow(() -> controller.own(user));
   }

   @Test
   void requestOfTheViewerIsNotChecked() throws Exception {
      SRPrincipal user = user("viewer", HOST);
      bean(ComposerObjectController.class).changeTitle(
         new ChangeVSObjectTextEvent(), user, dispatcher);
      verify(objectService).changeTitle(eq(ID), any(), eq(user), eq(dispatcher));
   }

   // opening a shared dashboard of the host organization in the composer needs the right of the
   // user's own organization, and messages run in the host organization while requests don't
   @Test
   void sharedDashboardNeedsAccessInTheOwnOrganization() throws Exception {
      withSharedDashboards(() -> {
         for(String name : new String[] { "orgDesigner", "orgAdmin" }) {
            SRPrincipal user = user(name, ORG);
            ThreadContext.setContextPrincipal(user);
            assertTrue(hasComposerAccess(user), name);
            readText(ID, user);
            verify(textService).getTextPropertyDialogModel(ID, "Text1", user);
            OrganizationManager.runInOrgScope(HOST, () -> {
               assertTrue(hasComposerAccess(user), name);
               writeText(user);
               return null;
            });
            verify(textService).setTextPropertyDialogModel(
               eq(ID), eq("Text1"), any(), any(), eq(user), eq(dispatcher));
         }

         SRPrincipal user = user("orgViewer", ORG);
         ThreadContext.setContextPrincipal(user);
         assertFalse(hasComposerAccess(user));
         assertThrows(java.lang.SecurityException.class, () -> readText(ID, user));
         OrganizationManager.runInOrgScope(HOST, () -> {
            assertFalse(hasComposerAccess(user));
            assertThrows(AlwaysShownMessageException.class, () -> writeText(user));
            return null;
         });
         return null;
      });
   }

   private boolean hasComposerAccess(Principal user) throws Exception {
      return securityEngine.checkPermission(
         user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS);
   }

   private static void withSharedDashboards(Callable<Void> call) throws Exception {
      SreeEnv.setProperty("security.exposeDefaultOrgToAll", "true");
      SreeEnv.save();

      try(MockedStatic<SUtil> sutil = Mockito.mockStatic(SUtil.class, CALLS_REAL_METHODS)) {
         sutil.when(SUtil::isMultiTenant).thenReturn(true);
         call.call();
      }
      finally {
         SreeEnv.remove("security.exposeDefaultOrgToAll");
         SreeEnv.save();
      }
   }

   private TextPropertyDialogModel readText(String id, Principal user) throws Exception {
      return bean(TextPropertyDialogController.class)
         .getTextPropertyDialogModel("Text1", id, user);
   }

   private OutputColumnModel[] outputColumns(String id, Principal user) throws Exception {
      return bean(DataOutputController.class).getOutputTableColumns("Query1", id, user);
   }

   private void writeText(Principal user) throws Exception {
      bean(TextPropertyDialogController.class).setTextPropertyDialogModel(
         "Text1", new TextPropertyDialogModel(), "", user, dispatcher);
   }

   private void move(Principal user) throws Exception {
      bean(ComposerObjectController.class).moveObject(
         new MoveVSObjectEvent(), user, dispatcher, "");
   }

   private <T> T bean(Class<T> type) {
      T bean = context.getBean(type);
      assertTrue(AopUtils.isCglibProxy(bean), type.getName());
      return bean;
   }

   private SRPrincipal user(String name, String org) {
      return builder.principalOf(name, org);
   }

   private static String refusal() {
      return Catalog.getCatalog().getString("composer.dashboard.authorization.permissionDenied");
   }

   @Configuration
   @EnableAspectJAutoProxy(proxyTargetClass = true)
   static class AopConfiguration {
   }

   @RequiresComposerAccess
   static class BaseController {
      @MessageMapping("inherited")
      public void inherited(Principal principal) {
      }

      @MessageMapping("packagePrivate")
      void packagePrivate(Principal principal) {
      }
   }

   static class DerivedController extends BaseController {
      @MessageMapping("own")
      public void own(Principal principal) {
      }
   }
}
