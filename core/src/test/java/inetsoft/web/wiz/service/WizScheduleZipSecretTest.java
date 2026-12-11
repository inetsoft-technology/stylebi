/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.web.wiz.service;

import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.web.wiz.service.WizScheduleService.EmailSpec;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83331, the zip secret id of a dashboard schedule's email is refused while the server keeps
 * no secrets store, unless the stored action already holds that id.
 */
@Tag("core")
class WizScheduleZipSecretTest {
   private static EmailSpec email(String password, String secretId) {
      return new EmailSpec(null, null, null, null, null, null, null, true, password, secretId,
                           null, null, null, null, null, null);
   }

   private static ViewsheetAction zipped() {
      ViewsheetAction action = new ViewsheetAction();
      action.setCompressFile(true);
      return action;
   }

   private static String apply(ViewsheetAction action, EmailSpec email, boolean same,
                               boolean secrets)
   {
      return WizScheduleService.applyZipSecret(action, email, same, false, "actions[0].email",
                                               secrets);
   }

   @Test
   void aSecretIdIsRefusedWhileTheServerKeepsNoSecrets() {
      ViewsheetAction action = zipped();
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         apply(action, email(null, "probe-secret-id"), false, false));
      assertTrue(e.getMessage().contains("actions[0].email.secretId"), e.getMessage());
      assertTrue(e.getMessage().contains("actions[0].email.password"), e.getMessage());
      assertFalse(action.isUseCredential());
      assertNull(action.getSecretId());
   }

   @Test
   void aSecretIdIsAcceptedWhileTheServerHasASecretsStore() {
      ViewsheetAction action = zipped();
      assertNull(apply(action, email(null, " probe-secret-id "), false, true));
      assertTrue(action.isUseCredential());
      assertEquals("probe-secret-id", action.getSecretId());
   }

   @Test
   void thePasswordControlIsAcceptedWhileTheServerKeepsNoSecrets() {
      ViewsheetAction action = zipped();
      assertEquals("pw", apply(action, email("pw", null), false, false));
      assertFalse(action.isUseCredential());
   }

   @Test
   void theSecretIdTheStoredActionHoldsIsAcceptedOnAnUpdate() {
      ViewsheetAction action = zipped();
      action.setUseCredential(true);
      action.setSecretId("old-id");
      assertNull(apply(action, email(null, "old-id"), true, false));
      assertEquals("old-id", action.getSecretId());
   }

   @Test
   void aDifferentSecretIdIsRefusedOnAnUpdate() {
      ViewsheetAction action = zipped();
      action.setUseCredential(true);
      action.setSecretId("old-id");
      assertThrows(IllegalArgumentException.class, () ->
         apply(action, email(null, "new-id"), true, false));
      assertEquals("old-id", action.getSecretId());
   }

   @Test
   void aSecretIdOnANewActionIsRefusedEvenIfTheCloneHoldsOne() {
      ViewsheetAction action = zipped();
      action.setUseCredential(true);
      action.setSecretId("old-id");
      assertThrows(IllegalArgumentException.class, () ->
         apply(action, email(null, "old-id"), false, false));
   }
}
