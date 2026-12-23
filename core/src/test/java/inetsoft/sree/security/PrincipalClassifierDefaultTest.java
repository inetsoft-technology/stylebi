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
package inetsoft.sree.security;

import inetsoft.sree.ClientInfo;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Without a classifier bean, {@link PrincipalClassifier#get()} returns the community default, for
 * which no principal is a service principal or a delegated session, whatever its properties.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PrincipalClassifierDefaultTest {
   @Test
   void getReturnsTheDefaultClassifierWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultPrincipalClassifier.class, PrincipalClassifier.get());
   }

   @Test
   void noPrincipalIsAServicePrincipalOrADelegatedSession() {
      PrincipalClassifier classifier = PrincipalClassifier.get();
      SRPrincipal plain = new SRPrincipal(new IdentityID("alice", "host-org"));
      SRPrincipal withProperties = new SRPrincipal(new IdentityID("bob", "host-org"));
      withProperties.setProperty("service", "true");
      withProperties.setProperty("delegated", "true");
      Principal other = () -> "carol";

      for(Principal principal : new Principal[] { plain, withProperties, other, null }) {
         assertFalse(classifier.isServicePrincipal(principal), String.valueOf(principal));
         assertFalse(classifier.isDelegatedSession(principal), String.valueOf(principal));
      }
   }

   /**
    * Bug #84090: without an extension, two sessions of one user are not interchangeable,
    * whatever properties either principal carries and in whichever order they are given.
    */
   @Test
   void noSessionMayShareARuntimeWithTheOwnerOfAnotherSession() {
      PrincipalClassifier classifier = PrincipalClassifier.get();
      SRPrincipal owner = new SRPrincipal(
         new ClientInfo(new IdentityID("alice", "host-org"), "127.0.0.1", "s1"),
         new IdentityID[0], 0L);
      SRPrincipal requester = new SRPrincipal(
         new ClientInfo(new IdentityID("alice", "host-org"), "127.0.0.1", "s2"),
         new IdentityID[0], 0L);
      owner.setProperty("service", "true");
      requester.setProperty("delegated", "true");

      assertFalse(classifier.mayShareRuntimeWithOwner(owner, requester));
      assertFalse(classifier.mayShareRuntimeWithOwner(requester, owner));
      assertFalse(classifier.mayShareRuntimeWithOwner(owner, owner));
      assertFalse(classifier.mayShareRuntimeWithOwner(null, requester));
      assertFalse(classifier.mayShareRuntimeWithOwner(owner, null));
   }
}
