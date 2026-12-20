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
package inetsoft.sree.internal.cluster.ignite;

import org.apache.ignite.cluster.ClusterNode;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.plugin.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84539: the join check that keeps two installs on one host from merging through the
 * default singleNode discovery ports. No Spring context: nothing here reaches
 * ConfigurationContext.
 */
@Tag("core")
class SingleNodeIsolationTest {
   private static ClusterNode node(String installId, boolean client, String... addresses) {
      ClusterNode node = mock(ClusterNode.class);
      when(node.isClient()).thenReturn(client);
      when(node.addresses()).thenReturn(Arrays.asList(addresses));
      when(node.attribute(SingleNodeIsolation.INSTALL_ATTR)).thenReturn(installId);
      when(node.id()).thenReturn(UUID.randomUUID());
      return node;
   }

   private static SingleNodeIsolation.Provider provider(String id, ClusterNode local)
      throws Exception
   {
      SingleNodeIsolation.Provider provider = new SingleNodeIsolation.Provider(id, "/opt/a");
      PluginContext ctx = mock(PluginContext.class, RETURNS_DEEP_STUBS);
      when(ctx.grid().cluster().localNode()).thenReturn(local);
      provider.start(ctx);
      return provider;
   }

   @Test
   void sameInstallIsAllowed() throws Exception {
      ClusterNode local = node("aaa", false, "127.0.0.1", "10.0.0.5");
      ClusterNode joiner = node("aaa", false, "127.0.0.1", "10.0.0.5");
      assertDoesNotThrow(() -> provider("aaa", local).validateNewNode(joiner));
   }

   @Test
   void differentInstallOnSameHostIsRefusedWithAReadableMessage() throws Exception {
      ClusterNode local = node("aaa", false, "127.0.0.1", "10.0.0.5");
      ClusterNode joiner = node("bbb", false, "127.0.0.1", "10.0.0.5");
      PluginValidationException e = assertThrows(
         PluginValidationException.class, () -> provider("aaa", local).validateNewNode(joiner));
      assertTrue(e.getMessage().contains("bbb"), e.getMessage());
      assertTrue(SingleNodeIsolation.findRefusal(e) != null ||
                 SingleNodeIsolation.refusalMessage("/opt/a").contains("/opt/a"));
      String message = SingleNodeIsolation.refusalMessage("/opt/a");
      assertTrue(message.contains("portNumber") && message.contains("tcpMembers"), message);
   }

   @Test
   void sameHostWhenOneNodeIsBoundToOneInterface() throws Exception {
      ClusterNode local = node("aaa", false, "127.0.0.1", "10.0.0.5", "172.17.0.1");
      ClusterNode joiner = node("bbb", false, "10.0.0.5");
      assertThrows(PluginValidationException.class,
                   () -> provider("aaa", local).validateNewNode(joiner));
   }

   @Test
   void differentInstallOnAnotherHostIsAllowed() throws Exception {
      // both hosts have the same docker bridge address, which is not enough
      ClusterNode local = node("aaa", false, "127.0.0.1", "10.0.0.5", "172.17.0.1");
      ClusterNode joiner = node("bbb", false, "127.0.0.1", "10.0.0.9", "172.17.0.1");
      assertDoesNotThrow(() -> provider("aaa", local).validateNewNode(joiner));
   }

   @Test
   void nodeWithoutAttributeIsAllowed() throws Exception {
      ClusterNode local = node("aaa", false, "127.0.0.1", "10.0.0.5");
      ClusterNode joiner = node(null, false, "127.0.0.1", "10.0.0.5");
      assertDoesNotThrow(() -> provider("aaa", local).validateNewNode(joiner));
   }

   @Test
   void clientIsAllowed() throws Exception {
      ClusterNode local = node("aaa", false, "127.0.0.1", "10.0.0.5");
      ClusterNode joiner = node("bbb", true, "127.0.0.1", "10.0.0.5");
      assertDoesNotThrow(() -> provider("aaa", local).validateNewNode(joiner));
   }

   @Test
   void singleNodeOffRegistersNoValidator() {
      IgniteConfiguration config = new IgniteConfiguration().setClientMode(false);
      SingleNodeIsolation.apply(config, false, "/opt/a");
      assertNull(config.getPluginProviders());
      assertEquals(SingleNodeIsolation.installId("/opt/a"),
                   config.getUserAttributes().get(SingleNodeIsolation.INSTALL_ATTR));
   }

   @Test
   void singleNodeOnRegistersTheValidatorOnce() {
      IgniteConfiguration config = new IgniteConfiguration().setClientMode(false);
      SingleNodeIsolation.apply(config, true, "/opt/a");
      SingleNodeIsolation.apply(config, true, "/opt/a");
      assertEquals(1, config.getPluginProviders().length);
   }

   @Test
   void clientConfigGetsNothing() {
      IgniteConfiguration config = new IgniteConfiguration();
      config.setClientMode(true);
      SingleNodeIsolation.apply(config, true, "/opt/a");
      assertNull(config.getUserAttributes());
      assertNull(config.getPluginProviders());
   }

   @Test
   void installIdIsStablePerHomeAndHidesThePath() {
      assertEquals(SingleNodeIsolation.installId("/opt/a"),
                   SingleNodeIsolation.installId("/opt/a"));
      assertNotEquals(SingleNodeIsolation.installId("/opt/a"),
                      SingleNodeIsolation.installId("/opt/b"));
      assertFalse(SingleNodeIsolation.installId("/opt/a").contains("opt"));
   }
}
