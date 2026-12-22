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
package inetsoft.report.composition;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.ClientInfo;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.PrincipalClassifier;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Worksheet;
import inetsoft.util.InvalidUserException;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84090: a runtime sheet is owned by the principal that opened it, and a request by another
 * principal is rejected with {@code InvalidUserException}. An embed opens the runtime with one
 * credential and calls the REST API with another, so the owner check now also asks the
 * {@link PrincipalClassifier} whether the requester may act for the owner, giving it the owner
 * and the requester (in that order). What the classifier answers for a same-user session is the
 * classifier's own contract; this class pins what the engine does with the answer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  WorksheetEngineOwnerToleranceTest.ClassifierConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Tag("core")
class WorksheetEngineOwnerToleranceTest {
   @Autowired ViewsheetService service;
   @Autowired PrincipalClassifier classifier;

   private WorksheetEngine engine;
   private SRPrincipal owner;
   private SRPrincipal sameUserOtherSession;
   private SRPrincipal otherUser;
   private RuntimeWorksheet rws;

   @BeforeEach
   void setUp() {
      reset(classifier);
      engine = (WorksheetEngine) service;
      owner = principal("alice", "host-org", "owner-session");
      sameUserOtherSession = principal("alice", "host-org", "other-session");
      otherUser = principal("bob", "host-org", "bob-session");
      rws = new RuntimeWorksheet(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "w", null),
         new Worksheet(), owner);
      engine.putRuntimeSheet("owner-tolerance-1", rws);
      ThreadContext.setContextPrincipal(null);
   }

   @AfterEach
   void tearDown() {
      engine.closeSheet("owner-tolerance-1", null);
      ThreadContext.setContextPrincipal(null);
   }

   @Test
   void theOwnerNeverNeedsTheClassifier() {
      assertSame(rws, engine.getSheet("owner-tolerance-1", owner, false));
      verifyNoInteractions(classifier);
   }

   @Test
   void getSheetAsksTheClassifierWithTheOwnerFirstAndAllowsWhatItAllows() {
      when(classifier.mayShareRuntimeWithOwner(owner, sameUserOtherSession)).thenReturn(true);

      assertSame(rws, engine.getSheet("owner-tolerance-1", sameUserOtherSession, false));
      verify(classifier).mayShareRuntimeWithOwner(owner, sameUserOtherSession);
   }

   @Test
   void getSheetRejectsWhatTheClassifierDoesNotAllow() {
      assertThrows(InvalidUserException.class,
                   () -> engine.getSheet("owner-tolerance-1", sameUserOtherSession, false));
      assertThrows(InvalidUserException.class,
                   () -> engine.getSheet("owner-tolerance-1", otherUser, false));
      verify(classifier).mayShareRuntimeWithOwner(owner, sameUserOtherSession);
      verify(classifier).mayShareRuntimeWithOwner(owner, otherUser);
   }

   @Test
   void closeSheetAsksTheClassifierWithTheOwnerFirstAndAllowsWhatItAllows() {
      when(classifier.mayShareRuntimeWithOwner(owner, sameUserOtherSession)).thenReturn(true);

      engine.closeSheet("owner-tolerance-1", sameUserOtherSession);

      verify(classifier).mayShareRuntimeWithOwner(owner, sameUserOtherSession);
      assertThrows(ExpiredSheetException.class,
                   () -> engine.getSheet("owner-tolerance-1", owner, false));
   }

   @Test
   void closeSheetRejectsWhatTheClassifierDoesNotAllowAndKeepsTheSheet() {
      assertThrows(InvalidUserException.class,
                   () -> engine.closeSheet("owner-tolerance-1", sameUserOtherSession));
      assertThrows(InvalidUserException.class,
                   () -> engine.closeSheet("owner-tolerance-1", otherUser));
      assertSame(rws, engine.getSheet("owner-tolerance-1", owner, false));
   }

   private static SRPrincipal principal(String name, String orgID, String session) {
      ClientInfo info = new ClientInfo(new IdentityID(name, orgID), "127.0.0.1", session);
      return new SRPrincipal(info, new IdentityID[0], 0L);
   }

   @Configuration
   static class ClassifierConfig {
      @Bean
      @Primary
      PrincipalClassifier testPrincipalClassifier() {
         return mock(PrincipalClassifier.class);
      }
   }
}
