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
import inetsoft.report.composition.*;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.util.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.ComposerControllerErrorHandler;
import inetsoft.web.composer.ComposerControllerErrorHandlerServiceProxy;
import inetsoft.web.composer.model.vs.TextPropertyDialogModel;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.*;
import inetsoft.web.composer.vs.controller.VSLayoutServiceProxy;
import inetsoft.web.factory.RemainingPathResolver;
import inetsoft.web.messaging.MessageAttributes;
import inetsoft.web.messaging.MessageContextHolder;
import inetsoft.web.notifications.NotificationService;
import inetsoft.web.portal.controller.database.*;
import inetsoft.web.security.ComposerAccessAspect;
import inetsoft.web.viewsheet.*;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.*;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.messaging.*;
import org.springframework.messaging.handler.invocation.HandlerMethodArgumentResolver;
import org.springframework.messaging.simp.*;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.socket.messaging.WebSocketAnnotationMethodMessageHandler;

import java.security.Principal;
import java.util.*;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * The requests of the text property dialog on a dashboard that is open in the viewer of the same
 * user, through the message and HTTP dispatch of Spring, the error handler of the composer, and
 * the real services and permissions.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  SecurityEngineDispatchConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("slow")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ComposerAccessViewerSessionTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String VS = "ComposerAccessVS";
   private static final String UNUSED_TABLE = "Unused1";
   private static final String AUTHOR_SCRIPT = "// author note";

   @Autowired ViewsheetService viewsheetService;
   @Autowired WorksheetService worksheetService;
   @Autowired SecurityEngineOverrides overrides;
   @Autowired SecurityEngine securityEngine;
   @Autowired Cluster cluster;
   @Autowired ApplicationContext ctx;
   @Autowired CoreLifecycleService lifecycle;
   @Autowired DataSourceRegistry registry;
   @Autowired RuntimeViewsheetRef ref;

   private final VSLayoutServiceProxy layoutService = mock(VSLayoutServiceProxy.class);
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private SecurityTestDataBuilder builder;
   private SecurityProvider provider;
   private AssetEntry entry;
   private AnnotationConfigApplicationContext controllers;
   private WebSocketAnnotationMethodMessageHandler messages;
   private MockMvc mvc;
   private Principal savedPrincipal;
   private Principal savedContextPrincipal;
   private final Map<String, Principal> opened = new LinkedHashMap<>();

   @BeforeAll
   void setUpAll() throws Exception {
      SecurityEngineOverrides.assertInstalled(securityEngine);
      builder = SecurityTestDataBuilder.create()
         .addRole("dashboardReaders", ORG)
         .addRole("dashboardDesigners", ORG)
         .addSysAdminRole("dashboardAdmins", ORG)
         .addUser("reader", ORG, "password")
         .addUser("designer", ORG, "password")
         .addUser("siteAdmin", ORG, "password")
         .addUserToRole("reader", "dashboardReaders", ORG)
         .addUserToRole("designer", "dashboardReaders", ORG)
         .addUserToRole("designer", "dashboardDesigners", ORG)
         .addUserToRole("siteAdmin", "dashboardAdmins", ORG)
         .grantPermission(ResourceType.REPORT, VS, ResourceAction.READ, "dashboardReaders",
                          Identity.ROLE, ORG)
         .grantPermission(ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS,
                          "dashboardDesigners", Identity.ROLE, ORG)
         .setup();
      provider = CompositeSecurityProvider.create(
         (FileAuthenticationProvider) ReflectionTestUtils.getField(builder, "authcProvider"),
         (AuthorizationProvider) ReflectionTestUtils.getField(builder, "authzProvider"));
      createDashboard();
      createControllers();
   }

   private void createDashboard() throws Exception {
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      Principal author = new XPrincipal(new IdentityID("author", ORG));
      entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, VS, null, ORG);
      AssetRepository.IGNORE_PERM.set(true);

      try {
         Worksheet ws = new Worksheet();
         EmbeddedTableAssembly unused = new EmbeddedTableAssembly(ws, UNUSED_TABLE);
         unused.setEmbeddedData(new XEmbeddedTable(
            new String[] { "string", "integer" },
            new Object[][] { { "name", "amount" }, { "a", 123456 }, { "b", 1 } }));
         ColumnRef amount = new ColumnRef(new AttributeRef(null, "amount"));
         amount.setDataType("integer");
         ColumnSelection columns = new ColumnSelection();
         columns.addAttribute(new ColumnRef(new AttributeRef(null, "name")));
         columns.addAttribute(amount);
         unused.setColumnSelection(columns, false);
         ws.addAssembly(unused);
         AssetEntry wsEntry = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, VS + "WS", null, ORG);
         repository.setSheet(wsEntry, ws, author, true);

         Viewsheet vs = new Viewsheet(wsEntry);
         vs.update(repository, null, null);
         TextVSAssembly text = new TextVSAssembly(vs, "Text1");
         text.setTextValue("static");
         ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setScript(AUTHOR_SCRIPT);
         vs.addAssembly(text);
         repository.setSheet(entry, vs, author, true);
      }
      finally {
         AssetRepository.IGNORE_PERM.remove();
      }
   }

   private void createControllers() {
      QueryManagerService queryManager = new QueryManagerService(
         mock(RuntimeQueryService.class), null, mock(DataSourceService.class), securityEngine,
         mock(ColumnCache.class));
      VSObjectTreeService tree = ctx.getBean(VSObjectTreeService.class);
      VSColumnHandler columns = new VSColumnHandler(viewsheetService);
      VSAssemblyInfoHandler infoHandler = new VSAssemblyInfoHandler(
         lifecycle, ctx.getBean(DataRefModelFactoryService.class),
         ctx.getBean(ParameterService.class), registry, queryManager);
      VSObjectPropertyService property = new VSObjectPropertyService(
         lifecycle, columns, tree, infoHandler, new VSWizardTemporaryInfoService(viewsheetService),
         ctx.getBean(VSCompositionService.class), ctx.getBean(SharedFilterService.class), registry,
         queryManager);
      TextPropertyDialogService service = new TextPropertyDialogService(
         property, new VSOutputService(columns, viewsheetService), viewsheetService,
         new VSDialogService(securityEngine, null), new VSTrapService(registry), infoHandler,
         queryManager);

      controllers = new AnnotationConfigApplicationContext();
      controllers.setParent(ctx);
      controllers.register(AopConfiguration.class);
      controllers.registerBean(ComposerAccessAspect.class,
                               () -> new ComposerAccessAspect(securityEngine));
      // not a managed bean, since destroying it would cancel its static timer
      controllers.getBeanFactory().registerSingleton("eventAspect", new EventAspect(
         ref, lifecycle, viewsheetService, layoutService, mock(EventAspectServiceProxy.class)));
      controllers.registerBean(
         TextPropertyDialogController.class, () -> new TextPropertyDialogController(
            ref, new TextPropertyDialogServiceProxy(cluster, worksheetService, service)));
      controllers.registerBean(NotificationService.class, () -> mock(NotificationService.class));
      controllers.registerBean(ComposerControllerErrorHandlerServiceProxy.class,
                               () -> mock(ComposerControllerErrorHandlerServiceProxy.class));
      controllers.registerBean(ComposerControllerErrorHandler.class);
      controllers.refresh();

      mvc = MockMvcBuilders
         .standaloneSetup(controllers.getBean(TextPropertyDialogController.class))
         .setControllerAdvice(controllers.getBean(ComposerControllerErrorHandler.class))
         .setCustomArgumentResolvers(new RemainingPathResolver())
         .build();

      SubscribableChannel channel = new ExecutorSubscribableChannel();
      messages = new WebSocketAnnotationMethodMessageHandler(
         channel, channel, new SimpMessagingTemplate(channel));
      messages.setDestinationPrefixes(List.of("/events"));
      messages.setCustomArgumentResolvers(List.of(
         new Resolver(CommandDispatcher.class, dispatcher), new LinkUriResolver()));
      messages.setApplicationContext(controllers);
      messages.afterPropertiesSet();
   }

   @AfterAll
   void tearDownAll() {
      if(controllers != null) {
         controllers.close();
      }

      overrides.clear();
      builder.teardown();
   }

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getPrincipal();
      savedContextPrincipal = ThreadContext.getContextPrincipal();
      overrides.setSecurityEnabled(true);
      overrides.setSecurityProvider(provider);
      reset(dispatcher, layoutService);
      when(dispatcher.detach()).thenReturn(dispatcher);
      when(dispatcher.iterator()).thenAnswer(inv -> Collections.emptyIterator());
   }

   @AfterEach
   void tearDown() {
      opened.forEach((id, user) -> {
         try {
            viewsheetService.closeViewsheet(id, user);
         }
         catch(Exception ignore) {
            // already closed
         }
      });
      opened.clear();
      ref.setRuntimeId(null);
      ThreadContext.setContextPrincipal(savedContextPrincipal);
      ThreadContext.setPrincipal(savedPrincipal);
   }

   @Test
   void viewOnlyUserCannotReadTheDialog() throws Exception {
      SRPrincipal user = user("reader");
      String id = open(user);
      mvc.perform(get("/api/composer/vs/text-property-dialog-model/Text1/" + id)
                     .principal(user).accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.message").value(
            Catalog.getCatalog().getString("http.error.unauthorized")))
         .andExpect(content().string(not(containsString(AUTHOR_SCRIPT))));
   }

   @Test
   void viewOnlyUserCannotApplyTheDialog() throws Exception {
      SRPrincipal user = user("reader");
      String id = open(user);
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(id, user);
      assertTrue(rvs.isViewer());
      int undoSize = rvs.size();
      TextPropertyDialogModel model = bindUnusedTable(builder.principalOf("siteAdmin", ORG));

      sendDialog(id, model, user);
      // the message is shown again when the request is repeated
      sendDialog(id, model, user);

      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, times(2)).sendCommand(commands.capture());
      verify(dispatcher, never()).sendCommand(any(), any());

      for(ViewsheetCommand command : commands.getAllValues()) {
         MessageCommand message = assertInstanceOf(MessageCommand.class, command);
         assertEquals(MessageCommand.Type.WARNING, message.getType());
         assertEquals(Catalog.getCatalog().getString(
            "composer.dashboard.authorization.permissionDenied"), message.getMessage());
      }

      assertEquals("static", text(id, user).getText());
      ScalarBindingInfo binding = text(id, user).getScalarBindingInfo();
      assertTrue(binding == null || binding.getTableName() == null);
      assertEquals(undoSize, rvs.size());
      verifyNoInteractions(layoutService);
   }

   @Test
   void userWithComposerAccessCanUseTheDialog() throws Exception {
      assertDialogWorks(user("designer"));
   }

   @Test
   void adminCanUseTheDialog() throws Exception {
      assertDialogWorks(user("siteAdmin"));
   }

   @Test
   void anonymousCanUseTheDialogWhenSecurityIsOff() throws Exception {
      overrides.setSecurityProvider(null);
      overrides.setSecurityEnabled(false);
      SRPrincipal user = user(XPrincipal.ANONYMOUS);
      assertDialogWorks(user, bindUnusedTable(user));
   }

   private void assertDialogWorks(SRPrincipal user) throws Exception {
      assertDialogWorks(user, bindUnusedTable(builder.principalOf("siteAdmin", ORG)));
   }

   private void assertDialogWorks(SRPrincipal user, TextPropertyDialogModel model)
      throws Exception
   {
      String id = open(user);
      mvc.perform(get("/api/composer/vs/text-property-dialog-model/Text1/" + id)
                     .principal(user).accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isOk())
         .andExpect(content().string(containsString(AUTHOR_SCRIPT)));

      sendDialog(id, model, user);
      assertEquals(123456, ((Number) text(id, user).getValue()).intValue());
      verify(layoutService).makeUndoable(id, user, dispatcher, null);
   }

   private void sendDialog(String id, TextPropertyDialogModel model, Principal user) {
      ref.setRuntimeId(id);
      SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create();
      headers.setDestination("/events/composer/vs/text-property-dialog-model/Text1");
      headers.setSessionId("session1");
      headers.setSessionAttributes(new HashMap<>());
      headers.setUser(user);
      headers.setLeaveMutable(true);
      Message<?> message = MessageBuilder.createMessage(model, headers.getMessageHeaders());
      MessageContextHolder.setMessageAttributes(new MessageAttributes(message));

      try {
         messages.handleMessage(message);
      }
      finally {
         MessageContextHolder.setMessageAttributes(null);
      }
   }

   /**
    * Builds the model that the dialog sends when the text is bound to the unused table.
    */
   private TextPropertyDialogModel bindUnusedTable(SRPrincipal user) throws Exception {
      String id = open(user);
      TextPropertyDialogModel model = controllers.getBean(TextPropertyDialogController.class)
         .getTextPropertyDialogModel("Text1", id, user);
      model.getDataOutputPaneModel().setTable(UNUSED_TABLE);
      model.getDataOutputPaneModel().setColumn("amount");
      model.getDataOutputPaneModel().setColumnType("integer");
      model.getDataOutputPaneModel().setAggregate("Max");
      return model;
   }

   private SRPrincipal user(String name) {
      SRPrincipal user = builder.principalOf(name, ORG);
      ThreadContext.setPrincipal(user);
      ThreadContext.setContextPrincipal(user);
      return user;
   }

   private String open(SRPrincipal user) throws Exception {
      String id = viewsheetService.openViewsheet(entry, user, true);
      opened.put(id, user);
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(id, user);
      rvs.getViewsheetSandbox().orElseThrow().reset(
         null, rvs.getViewsheet().getAssemblies(), new ChangedAssemblyList(), true, true, null);
      return id;
   }

   private TextVSAssemblyInfo text(String id, Principal user) throws Exception {
      return (TextVSAssemblyInfo) viewsheetService.getViewsheet(id, user).getViewsheet()
         .getAssembly("Text1").getVSAssemblyInfo();
   }

   @Configuration
   @EnableAspectJAutoProxy(proxyTargetClass = true)
   static class AopConfiguration {
   }

   private record Resolver(Class<?> type, Object value) implements HandlerMethodArgumentResolver {
      @Override
      public boolean supportsParameter(MethodParameter parameter) {
         return parameter.getParameterType() == type;
      }

      @Override
      public Object resolveArgument(MethodParameter parameter, Message<?> message) {
         return value;
      }
   }

   private static final class LinkUriResolver implements HandlerMethodArgumentResolver {
      @Override
      public boolean supportsParameter(MethodParameter parameter) {
         return parameter.hasParameterAnnotation(LinkUri.class);
      }

      @Override
      public Object resolveArgument(MethodParameter parameter, Message<?> message) {
         return "";
      }
   }
}
