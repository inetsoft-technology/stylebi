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
package inetsoft.util.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the cloud runner properties that refer to an existing secret for the master password
 * (Bug #85844).
 */
@Tag("core")
class CloudRunnerMasterPasswordConfigTest {
   // an older server cannot load a configuration file that holds a property that it does not know
   @Test
   void unsetReferencesAreNotWritten() {
      CloudRunnerConfig cloudRunner = new CloudRunnerConfig();
      cloudRunner.setType("kubernetes");
      cloudRunner.setAzure(new AzureCloudRunnerConfig());
      cloudRunner.setGoogle(new GoogleCloudRunnerConfig());
      cloudRunner.setKubernetes(new KubernetesCloudRunnerConfig());
      InetsoftConfig config = new InetsoftConfig();
      config.setCloudRunner(cloudRunner);

      String text = config.toString();
      // toString() only logs a failure to serialize, so check that the beans were written
      assertTrue(text.contains("kubernetes"), text);

      for(String name : List.of("masterPasswordSecret", "masterPasswordKeyVaultUrl",
                                "masterPasswordIdentityId"))
      {
         assertFalse(text.contains(name), text);
      }
   }

   @Test
   void referencesAreSetFromProperties() {
      Map<String, String> properties = Map.of(
         "kubernetes.masterPasswordSecretName", "secret",
         "kubernetes.masterPasswordSecretKey", "key",
         "azure.masterPasswordKeyVaultUrl", "https://vault.vault.azure.net/secrets/master",
         "azure.masterPasswordIdentityId", "identity",
         "google.masterPasswordSecret", "projects/p/secrets/master",
         "google.masterPasswordSecretVersion", "3");
      String prefix = "inetsoftConfig.cloudRunner.";
      InetsoftConfig config = new InetsoftConfig();

      try {
         properties.forEach((name, value) -> System.setProperty(prefix + name, value));
         new PropertyProcessor().applyProperties(config);
      }
      finally {
         properties.keySet().forEach(name -> System.clearProperty(prefix + name));
      }

      CloudRunnerConfig cloudRunner = config.getCloudRunner();
      assertEquals("secret", cloudRunner.getKubernetes().getMasterPasswordSecretName());
      assertEquals("key", cloudRunner.getKubernetes().getMasterPasswordSecretKey());
      assertEquals("https://vault.vault.azure.net/secrets/master",
                   cloudRunner.getAzure().getMasterPasswordKeyVaultUrl());
      assertEquals("identity", cloudRunner.getAzure().getMasterPasswordIdentityId());
      assertEquals("projects/p/secrets/master", cloudRunner.getGoogle().getMasterPasswordSecret());
      assertEquals("3", cloudRunner.getGoogle().getMasterPasswordSecretVersion());
   }
}
