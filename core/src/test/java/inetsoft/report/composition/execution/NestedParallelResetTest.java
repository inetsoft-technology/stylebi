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

package inetsoft.report.composition.execution;

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The parallel reset of the nested viewsheets: it must not wait for a lock that the requesting
 * thread holds, and the user messages of the workers must reach the requesting thread.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class NestedParallelResetTest {
   private Principal savedPrincipal;
   private ExecutorService executor;
   private ViewsheetSandbox box;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      executor = Executors.newSingleThreadExecutor();
   }

   @AfterEach
   void cleanup() {
      executor.shutdownNow();

      if(box != null) {
         box.dispose();
      }

      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   // refreshViewsheet resets with the write lock of the sandbox held, and a worker that created
   // the sandbox of a viewsheet at the second level waited for that lock for ever
   @Test
   void resetWithTheRootWriteLockHeldDoesNotDeadlock() throws Exception {
      Viewsheet wrapper = wrapper(3, 3);
      box = new ViewsheetSandbox(
         wrapper, AbstractSheet.SHEET_RUNTIME_MODE, null, false, wrapper.getEntry());
      Future<?> future = executor.submit(() -> {
         box.lockWrite();

         try {
            box.processOnInit();
            box.reset(null, wrapper.getAssemblies(), new ChangedAssemblyList(), true, true, null);
         }
         finally {
            box.unlockWrite();
         }
      });

      try {
         future.get(60, TimeUnit.SECONDS);
      }
      catch(TimeoutException ex) {
         fail("the reset of the nested viewsheets did not finish: deadlock");
      }

      // all the sandboxes of the second level exist
      assertNotNull(box.getSandbox("Viewsheet1"));
      assertNotNull(box.getSandbox("Viewsheet1.Viewsheet11"));
      assertNotNull(box.getSandbox("Viewsheet3.Viewsheet33"));
   }

   @Test
   void userMessagesOfAnotherThreadAreHandedOver() throws Exception {
      CoreTool.clearUserMessage();
      long errors = CoreTool.getErrorMessageCount();
      List<UserMessage> taken = executor.submit(() -> {
         CoreTool.addUserMessage(new UserMessage("warn", ConfirmException.WARNING));
         CoreTool.addUserMessage(new UserMessage("error", ConfirmException.ERROR));
         List<UserMessage> list = CoreTool.drainUserMessages();
         // nothing is left on the thread that did the work
         assertNull(CoreTool.getUserMessage());
         return list;
      }).get();

      assertEquals(2, taken.size());
      CoreTool.restoreUserMessages(taken);
      assertEquals(errors + 1, CoreTool.getErrorMessageCount());
      UserMessage merged = CoreTool.getUserMessage();
      assertNotNull(merged);
      assertTrue(merged.getMessage().contains("warn"));
      assertTrue(merged.getMessage().contains("error"));
   }

   private static Viewsheet wrapper(int children, int grandChildren) throws Exception {
      Viewsheet wrapper = sheet("wrapper");

      for(int i = 1; i <= children; i++) {
         Viewsheet child = sheet("child" + i);
         child.createVSAssembly("Viewsheet" + i);

         for(int j = 1; j <= grandChildren; j++) {
            Viewsheet grand = sheet("grand" + i + j);
            grand.createVSAssembly("Viewsheet" + i + j);
            child.addAssembly(grand);
         }

         wrapper.addAssembly(child);
      }

      return wrapper;
   }

   private static Viewsheet sheet(String name) throws Exception {
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, new Worksheet());
      vs.setEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         "test/NestedParallelResetTest/" + name, null, Organization.getDefaultOrganizationID()));
      return vs;
   }
}
