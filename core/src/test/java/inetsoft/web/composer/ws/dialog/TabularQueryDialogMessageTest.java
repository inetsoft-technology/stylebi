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
package inetsoft.web.composer.ws.dialog;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.Config;
import inetsoft.util.*;
import inetsoft.web.notifications.NotificationMessage;
import inetsoft.web.notifications.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83224: a button of a tabular query, such as Load File, can only report why it failed with
 * a user message, and the refresh request of the worksheet query dialog never delivered it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  TabularQueryDialogMessageTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TabularQueryDialogMessageTest {
   @BeforeEach
   void setUp() throws Exception {
      Tool.clearUserMessage();
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class), eq(ResourceType.DATA_SOURCE),
                                          anyString(), eq(ResourceAction.READ)))
         .thenReturn(true);
      messagingTemplate = mock(SimpMessagingTemplate.class);
      controller = new TabularQueryDialogController(
         mock(TabularQueryDialogServiceProxy.class), mock(FileSystemService.class),
         securityEngine, new NotificationService(messagingTemplate, mock(Cluster.class)));

      request = mock(HttpServletRequest.class);
      HttpSession session = mock(HttpSession.class);
      when(request.getSession()).thenReturn(session);
      when(session.getId()).thenReturn("session1");

      query = new LoadQuery();
      tabularUtil = mockStatic(TabularUtil.class, CALLS_REAL_METHODS);
      tabularUtil.when(() -> TabularUtil.createQuery(DS)).thenReturn(query);
   }

   @AfterEach
   void tearDown() {
      tabularUtil.close();
      Tool.clearUserMessage();
   }

   @Test
   void messageOfAClickedButtonIsSentToTheUser() throws Exception {
      TabularView view = refresh(null);
      query.failure = "The file was not found.";
      click(view);

      refresh(view);

      ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
      verify(messagingTemplate).convertAndSendToUser(
         eq("bob"), eq("/notifications"), sent.capture());
      assertEquals("The file was not found.",
                   ((NotificationMessage) sent.getValue()).message());
      assertNull(Tool.getUserMessage());
   }

   @Test
   void nothingIsSentWhenTheRefreshAddsNoMessage() throws Exception {
      // left on the pooled thread by something else, not part of this refresh
      Tool.addUserMessage("stale");
      TabularView view = refresh(null);
      click(view);

      refresh(view);

      verifyNoInteractions(messagingTemplate);
   }

   private TabularView refresh(TabularView view) throws Exception {
      return controller.refreshTabularView(view, DS, null, null, USER, request);
   }

   private static void click(TabularView view) {
      for(TabularView child : view.getViews()) {
         if(child.getButton() != null) {
            child.getButton().setClicked(true);
         }

         click(child);
      }
   }

   private TabularQueryDialogController controller;
   private SimpMessagingTemplate messagingTemplate;
   private HttpServletRequest request;
   private LoadQuery query;
   private MockedStatic<TabularUtil> tabularUtil;
   private static final String DS = "files";
   private static final Principal USER = () -> "bob";

   @Configuration
   static class TestConfig {
      // LayoutCreator reads the resource bundle of the query type from Config
      @Bean
      Config config() {
         return mock(Config.class);
      }

      @Bean
      XRepository xRepository() {
         return mock(XRepository.class);
      }
   }

   @View(vertical = true, value = {
      @View1(type = ViewType.BUTTON, text = "Load File",
         button = @Button(type = ButtonType.METHOD, method = "loadFile"))
   })
   public static class LoadQuery extends TabularQuery {
      public LoadQuery() {
         super("TEST_LOAD_MESSAGE");
      }

      public void loadFile(String sessionId) {
         if(failure != null) {
            Tool.addUserMessage(failure);
         }
      }

      private String failure;
   }
}
