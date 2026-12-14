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
package inetsoft.web.wiz;

import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetPermissionException;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/** How a repository or Visual Composer refusal is described to a wiz caller. */
@Tag("core")
class WizPermissionDeniedTranslateTest {
   private static AssetPermissionException denied(ResourceAction action, AssetEntry.Type type,
                                                  String path)
   {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null, "host-org");
      return new AssetPermissionException("denied " + path, action, entry);
   }

   @Test
   void anotherUsersWorkingCopyIsNotYours() {
      for(String root : new String[] { WizUtil.SESSION_VISUALIZATION_FOLDER,
                                       WizUtil.SESSION_WORKSHEET_FOLDER })
      {
         WizPermissionDeniedException d = WizPermissionDeniedException.translate(
            denied(ResourceAction.READ, AssetEntry.Type.VIEWSHEET, root + "/some-uuid"));
         assertEquals(WizPermissionDeniedException.Code.NOT_YOURS, d.getCode());
         assertFalse(d.toBody().toString().contains(root));
      }
   }

   @Test
   void aFolderWriteIsFolderWriteDeniedAndNamesTheFolderNotTheRoot() {
      WizPermissionDeniedException d = WizPermissionDeniedException.translate(denied(
         ResourceAction.WRITE, AssetEntry.Type.REPOSITORY_FOLDER,
         "visualization-components-b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c/Finance/Q4"));

      assertEquals(WizPermissionDeniedException.Code.FOLDER_WRITE_DENIED, d.getCode());
      Map<String, Object> body = d.toBody();
      assertEquals("permission_denied", body.get("error"));
      assertEquals("Visualization Components/Finance/Q4",
                   ((Map<?, ?>) body.get("resource")).get("displayName"));
      assertFalse(body.toString().contains("b4f2e8c1"));
      assertEquals("stylebi_admin", ((Map<?, ?>) body.get("remediation")).get("actor"));
      assertEquals(false, ((Map<?, ?>) body.get("remediation")).get("retry"));
      assertEquals(body.get("message"), body.get("errorMessage"));
   }

   private static final String UUID_TEXT = "b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c";

   private static void assertNamed(WizPermissionDeniedException d) {
      Map<String, Object> body = d.toBody();
      Map<?, ?> resource = (Map<?, ?>) body.get("resource");
      String display = (String) resource.get("displayName");
      String label = (String) ((Map<?, ?>) ((java.util.List<?>) body.get("required")).get(0))
         .get("label");
      String message = (String) body.get("message");

      assertFalse(display.isBlank(), "displayName is empty");
      assertEquals("WRITE on " + display, label);
      assertTrue(message.contains("save into \"" + display + "\""), message);
      assertTrue(message.matches("(?s).*save into \"[^\"]+\".*"), message);
      assertFalse(body.toString().contains("b4f2e8c1"), "uuid leaked: " + body);
   }

   @Test
   void theRepositoryRootIsNamedAndTheRemedyIsForAnAdministrator() {
      for(String path : new String[] { "/", "//" }) {
         for(AssetEntry.Type type : new AssetEntry.Type[] { AssetEntry.Type.FOLDER,
                                                            AssetEntry.Type.REPOSITORY_FOLDER })
         {
            WizPermissionDeniedException d = WizPermissionDeniedException.translate(
               denied(ResourceAction.WRITE, type, path));

            assertEquals(WizPermissionDeniedException.Code.FOLDER_WRITE_DENIED, d.getCode());
            assertNamed(d);
            assertEquals("the repository root",
                         ((Map<?, ?>) d.toBody().get("resource")).get("displayName"));
            assertEquals("folder", ((Map<?, ?>) d.toBody().get("resource")).get("kind"));
            assertEquals("stylebi_admin",
                         ((Map<?, ?>) d.toBody().get("remediation")).get("actor"));
            assertFalse(d.getMessage().contains("choose another folder"), d.getMessage());
            assertEquals(d.getMessage(), d.toBody().get("errorMessage"));
         }
      }
   }

   @Test
   void aLeadingSlashDoesNotLeakTheRootUuid() {
      String[][] cases = {
         { "/visualization-components-" + UUID_TEXT, "Visualization Components" },
         { "/visualization-components-" + UUID_TEXT + "/Sub", "Visualization Components/Sub" },
         { "/worksheet-components-" + UUID_TEXT, "Worksheet Components" },
         { "worksheet-components-" + UUID_TEXT, "Worksheet Components" }
      };

      for(String[] c : cases) {
         WizPermissionDeniedException d = WizPermissionDeniedException.translate(
            denied(ResourceAction.WRITE, AssetEntry.Type.FOLDER, c[0]));

         assertNamed(d);
         assertEquals(c[1], ((Map<?, ?>) d.toBody().get("resource")).get("displayName"));
         assertTrue(d.getMessage().contains("choose another folder"), d.getMessage());
      }
   }

   @Test
   void aSavedChartIsNamedWithoutItsUuid() {
      WizPermissionDeniedException d = WizPermissionDeniedException.translate(denied(
         ResourceAction.DELETE, AssetEntry.Type.VIEWSHEET,
         "visualization-components-b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c/Sales/"
            + "695dabbd-cf34-4479-a698-22d136f55e21"));

      assertEquals(WizPermissionDeniedException.Code.ENTRY_DELETE_DENIED, d.getCode());
      assertEquals("Visualization Components/Sales/(saved chart)",
                   ((Map<?, ?>) d.toBody().get("resource")).get("displayName"));
   }

   @Test
   void readAndWriteOnAnEntryHaveTheirOwnCodes() {
      assertEquals(WizPermissionDeniedException.Code.ENTRY_READ_DENIED,
         WizPermissionDeniedException.translate(
            denied(ResourceAction.READ, AssetEntry.Type.WORKSHEET, "Sales/Report")).getCode());
      assertEquals(WizPermissionDeniedException.Code.ENTRY_WRITE_DENIED,
         WizPermissionDeniedException.translate(
            denied(ResourceAction.WRITE, AssetEntry.Type.WORKSHEET, "Sales/Report")).getCode());
   }

   @Test
   void theVisualComposerRefusalIsActionDeniedEvenWhenWrapped() {
      String message = Catalog.getCatalog().getString("composer.authorization.permissionDenied");
      WizPermissionDeniedException d = WizPermissionDeniedException.translate(
         new RuntimeException("wrapper", new SecurityException(message)));

      assertNotNull(d);
      assertEquals(WizPermissionDeniedException.Code.ACTION_DENIED, d.getCode());
   }

   @Test
   void otherFailuresAreNotDescribed() {
      assertNull(WizPermissionDeniedException.translate(new IllegalArgumentException("x")));
      assertNull(WizPermissionDeniedException.translate(new SecurityException("something else")));
      assertNull(WizPermissionDeniedException.translate(null));
   }

   @Test
   void theAdviceAnswers403ForARepositoryRefusalAndTheComposerRefusal() throws Exception {
      MockMvc mvc = standaloneSetup(new Thrower())
         .setControllerAdvice(new WizControllerErrorHandler())
         .setMessageConverters(new MappingJackson2HttpMessageConverter()).build();

      mvc.perform(get("/t").param("k", "asset"))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("permission_denied"))
         .andExpect(jsonPath("$.code").value("ENTRY_READ_DENIED"));
      mvc.perform(get("/t").param("k", "composer"))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.code").value("ACTION_DENIED"));
      mvc.perform(get("/t").param("k", "physical"))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("permission_denied"))
         .andExpect(jsonPath("$.code").value("PHYSICAL_TABLE_DENIED"))
         .andExpect(jsonPath("$.message").value(
            org.hamcrest.Matchers.containsString("Physical Table")))
         .andExpect(jsonPath("$.remediation.actor").value("stylebi_admin"))
         .andExpect(jsonPath("$.remediation.retry").value(false))
         .andExpect(jsonPath("$.required[0].name").value("Physical Table"));
      mvc.perform(get("/t").param("k", "freeformsql"))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("permission_denied"))
         .andExpect(jsonPath("$.code").value("FREE_FORM_SQL_DENIED"))
         .andExpect(jsonPath("$.message").value(
            org.hamcrest.Matchers.containsString("Free Form SQL")))
         .andExpect(jsonPath("$.remediation.actor").value("stylebi_admin"))
         .andExpect(jsonPath("$.required[0].name").value("Free Form SQL"));
      // a SecurityException that is neither keeps the legacy answer
      mvc.perform(get("/t").param("k", "other"))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("Forbidden"));
   }

   @Test
   void physicalTableDeniedNamesThePermissionAndNeverThePrincipal() {
      WizPermissionDeniedException d = WizPermissionDeniedException.physicalTableDenied();
      assertEquals(WizPermissionDeniedException.Code.PHYSICAL_TABLE_DENIED, d.getCode());
      assertSame(d, WizPermissionDeniedException.translate(d));
      assertTrue(d.getMessage().contains("Physical Table"), d.getMessage());
      assertFalse(d.toBody().toString().contains("Principal["));
   }

   @Test
   void freeFormSqlDeniedNamesThePermissionNotTheGenericComposerText() {
      WizPermissionDeniedException d = WizPermissionDeniedException.freeFormSqlDenied();
      assertEquals(WizPermissionDeniedException.Code.FREE_FORM_SQL_DENIED, d.getCode());
      assertSame(d, WizPermissionDeniedException.translate(d));
      assertTrue(d.getMessage().contains("Free Form SQL"), d.getMessage());
   }

   @RestController
   static class Thrower {
      @GetMapping("/t")
      String t(@RequestParam("k") String kind) {
         switch(kind) {
         case "asset":
            throw denied(ResourceAction.READ, AssetEntry.Type.WORKSHEET, "Sales/Report");
         case "composer":
            throw new SecurityException(
               Catalog.getCatalog().getString("composer.authorization.permissionDenied"));
         case "physical":
            throw WizPermissionDeniedException.physicalTableDenied();
         case "freeformsql":
            throw WizPermissionDeniedException.freeFormSqlDenied();
         default:
            throw new SecurityException("other");
         }
      }
   }
}
