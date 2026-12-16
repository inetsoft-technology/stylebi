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
package inetsoft.test;

import inetsoft.report.composition.WorksheetService;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.CoreTool;
import org.junit.jupiter.api.extension.*;

/**
 * Clears the per-request message and error thread-locals that
 * {@code inetsoft.web.ThreadLocalCleanupFilter} clears around every top-level HTTP request: the
 * pending user messages, the {@link WorksheetService#ASSET_EXCEPTIONS} list and
 * {@link AssetRepository#ASSET_ERRORS}. It also clears the assembly name that new user messages
 * are tagged with. The thread principal is reset by {@link ThreadPrincipalResetExtension}.
 * <p>
 * A surefire fork runs every test class on the same main thread and no filter runs there, so
 * whatever one class leaves in these thread-locals is read by a later class in the same fork as
 * if it were its own: a viewsheet write drains the exception list and the user messages as
 * errors. Which classes share a fork depends on scheduling, so the result was an intermittent
 * failure in an unrelated class (Bug #83534, Bug #83482). Clearing before and after each class
 * gives every class the clean thread that production gives every request. core/pom.xml lists
 * this class in {@code junit.jupiter.extensions.autodetection.include} and it is registered in
 * META-INF/services, so it applies to every core test class.
 */
public final class RequestThreadStateResetExtension implements BeforeAllCallback, AfterAllCallback {
   @Override
   public void beforeAll(ExtensionContext context) {
      clear();
   }

   @Override
   public void afterAll(ExtensionContext context) {
      clear();
   }

   private static void clear() {
      CoreTool.clearUserMessage();
      CoreTool.clearUserMessageAssemblyName();
      WorksheetService.ASSET_EXCEPTIONS.remove();
      AssetRepository.ASSET_ERRORS.remove();
   }
}
