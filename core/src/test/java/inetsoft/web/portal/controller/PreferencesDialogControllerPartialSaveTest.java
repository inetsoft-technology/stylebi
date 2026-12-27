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
package inetsoft.web.portal.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import inetsoft.web.WebConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Bug #85049: a preferences save that leaves out a field, or sends it as null, must not change
 * the stored setting of that field. Sends JSON to the real controller through the application's
 * message converters, and reads the results back from the real user and preference storage.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreferencesDialogControllerPartialSaveTest {
   @BeforeEach
   void setUp() throws Exception {
      savedPrincipal = ThreadContext.getContextPrincipal();

      provider = new FileAuthenticationProvider();
      AuthenticationChain authcChain = new AuthenticationChain();
      authcChain.setProviders(List.of(provider));
      authcChain.saveConfiguration();

      FileAuthorizationProvider authz = new FileAuthorizationProvider();
      authz.setProviderName("Primary");
      AuthorizationChain authzChain = new AuthorizationChain();
      authzChain.setProviders(List.of(authz));
      authzChain.saveConfiguration();

      SreeEnv.setProperty("security.enabled", "true");
      SreeEnv.save();
      SecurityEngine.getSecurity().init();

      // UserEnv has a static cache, so every test needs a user name of its own
      userId = new IdentityID("prefs85049_" + (++userCount), ORG);
      provider.addUser(new FSUser(
         userId, EMAILS.clone(), new String[0], new IdentityID[0], "", ""));
      user = new SRPrincipal(userId, new IdentityID[0], new String[0], ORG, userCount);
      ThreadContext.setContextPrincipal(user);

      PortalThemesManager themes = mock(PortalThemesManager.class);
      when(themes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)).thenReturn(true);

      List<HttpMessageConverter<?>> converters = new ArrayList<>();
      new WebConfig().configureMessageConverters(converters);
      mvc = MockMvcBuilders
         .standaloneSetup(new PreferencesDialogController(
            mock(AnalyticRepository.class), SecurityEngine.getSecurity(), themes,
            mock(CustomThemesManager.class)))
         .setMessageConverters(converters.toArray(new HttpMessageConverter<?>[0]))
         .build();
   }

   @AfterEach
   void tearDown() {
      try {
         if(userId != null) {
            DataSpace.getDataSpace().delete("sreeUserData", preferenceFile());
            provider.removeUser(userId);
         }
      }
      finally {
         ThreadContext.setContextPrincipal(savedPrincipal);
         provider.tearDown();
         SreeEnv.remove("security.enabled");
      }
   }

   @Test
   void omittedHistoryBar_neverSet_staysUnset() throws Exception {
      assertTrue(historyBarStatus(), "the test expects the history bar to be on by default");

      save("{" + EMAIL_FIELD + "}");

      assertFalse(storedPreferences().contains("historyBarEnable"),
                  "a user who never chose must keep following portal.history.bar");
      assertTrue(historyBarStatus());
   }

   @Test
   void omittedHistoryBar_setOn_staysOn() throws Exception {
      save("{" + EMAIL_FIELD + ",\"historyBarEnabled\":true}");
      assertStoredHistoryBar(true);

      save("{" + EMAIL_FIELD + "}");

      assertStoredHistoryBar(true);
   }

   @Test
   void nullHistoryBar_setOn_staysOn() throws Exception {
      save("{" + EMAIL_FIELD + ",\"historyBarEnabled\":true}");
      assertStoredHistoryBar(true);

      save("{" + EMAIL_FIELD + ",\"historyBarEnabled\":null}");

      assertStoredHistoryBar(true);
   }

   @Test
   void explicitFalseHistoryBar_turnsItOff() throws Exception {
      save("{" + EMAIL_FIELD + ",\"historyBarEnabled\":true}");
      assertStoredHistoryBar(true);

      save("{" + EMAIL_FIELD + ",\"historyBarEnabled\":false}");

      assertStoredHistoryBar(false);
   }

   @Test
   void omittedEmail_keepsAddresses() throws Exception {
      save("{\"historyBarEnabled\":false}");

      assertArrayEquals(EMAILS, storedEmails());
      assertStoredHistoryBar(false);
   }

   @Test
   void nullEmail_keepsAddresses() throws Exception {
      save("{\"email\":null,\"historyBarEnabled\":false}");

      assertArrayEquals(EMAILS, storedEmails());
      assertStoredHistoryBar(false);
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "   " })
   void emptyEmail_clearsAddresses(String email) throws Exception {
      save("{\"email\":\"" + email + "\",\"historyBarEnabled\":true}");

      assertArrayEquals(new String[0], storedEmails());
   }

   // what the portal's dialog does when OK is pressed without a change
   @Test
   void modelPostedBack_changesNothing() throws Exception {
      save(getModel());

      assertArrayEquals(EMAILS, storedEmails());
      assertStoredHistoryBar(true);
   }

   @Test
   void historyBarJsonName_isUnchanged() throws Exception {
      JsonNode model = new ObjectMapper().readTree(getModel());

      assertTrue(model.path("historyBarEnabled").isBoolean(), model.toString());
      assertTrue(model.path("historyBarEnabled").booleanValue(), model.toString());
   }

   private void save(String json) throws Exception {
      MockHttpServletResponse response = mvc.perform(
         post("/api/portal/preferences-dialog-model").principal(user)
            .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn().getResponse();
      assertEquals(200, response.getStatus(), response.getContentAsString());
   }

   private String getModel() throws Exception {
      MockHttpServletResponse response = mvc.perform(
         get("/api/portal/preferences-dialog-model").principal(user)).andReturn().getResponse();
      assertEquals(200, response.getStatus());
      return response.getContentAsString();
   }

   private boolean historyBarStatus() throws Exception {
      return Boolean.parseBoolean(mvc.perform(
         get("/api/portal/get-history-bar-status").principal(user))
         .andReturn().getResponse().getContentAsString());
   }

   private void assertStoredHistoryBar(boolean expected) throws Exception {
      String stored = storedPreferences();
      int index = stored.indexOf("historyBarEnable");
      assertTrue(index >= 0, "no stored history bar setting: " + stored);
      assertTrue(stored.substring(index).contains(expected + ""), stored);
      assertFalse(stored.substring(index).contains(!expected + ""), stored);
      assertEquals(expected, historyBarStatus());
   }

   /** The user's preference file, not the in-memory copy that UserEnv keeps. */
   private String storedPreferences() throws Exception {
      try(InputStream in =
             DataSpace.getDataSpace().getInputStream("sreeUserData", preferenceFile()))
      {
         return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   /** The addresses as a second provider instance reads them from the user storage. */
   private String[] storedEmails() {
      FileAuthenticationProvider reader = new FileAuthenticationProvider();

      try {
         return reader.getUser(userId).getEmails();
      }
      finally {
         reader.tearDown();
      }
   }

   private String preferenceFile() {
      return userId.getName() + "_" + ORG + ".xml";
   }

   private FileAuthenticationProvider provider;
   private IdentityID userId;
   private SRPrincipal user;
   private Principal savedPrincipal;
   private MockMvc mvc;
   private static int userCount;
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String[] EMAILS = { "a@x.com", "b@x.com" };
   private static final String EMAIL_FIELD = "\"email\":\"a@x.com,b@x.com\"";
}
