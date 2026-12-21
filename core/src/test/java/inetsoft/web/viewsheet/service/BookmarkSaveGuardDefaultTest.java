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
package inetsoft.web.viewsheet.service;

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Without a guard bean, {@link BookmarkSaveGuard#get()} returns the community default, which adds
 * no check to saving a bookmark: it neither throws nor reads the repository.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class BookmarkSaveGuardDefaultTest {
   @Test
   void getReturnsTheDefaultGuardWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultBookmarkSaveGuard.class, BookmarkSaveGuard.get());
   }

   @Test
   void defaultGuardAddsNoCheck() {
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "folder/sheet", null);
      SRPrincipal principal = new SRPrincipal(new IdentityID("alice", "host-org"));

      assertDoesNotThrow(() -> BookmarkSaveGuard.get().check(
         repository, entry, principal, "bookmark"));
      assertDoesNotThrow(() -> BookmarkSaveGuard.get().check(repository, entry, null, null));
      verifyNoInteractions(repository);
   }
}
