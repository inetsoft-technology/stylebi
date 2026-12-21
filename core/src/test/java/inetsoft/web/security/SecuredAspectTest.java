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
package inetsoft.web.security;

/*
 * Regression coverage for the community half of Bug #73926 (commit 04dfb3074): SecuredAspect used
 * to throw the CHECKED inetsoft.sree.security.SecurityException when a @Secured check failed.
 * Spring AOP proxies wrap a checked exception thrown from a method that does not declare it in
 * an UndeclaredThrowableException, which is not a SecurityException at all, so
 * ControllerErrorHandler's @ExceptionHandler(SecurityException.class) never matched and a 403
 * became a 500. The fix switched the thrown type to the unchecked java.lang.SecurityException and
 * added it to ControllerErrorHandler's handler alongside the original checked type (kept for any
 * other code path that still throws it directly). This class had zero test coverage of either half
 * of that fix before this file.
 */

import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.log.LogManager;
import inetsoft.web.admin.authz.ComponentAuthorizationService;
import inetsoft.web.portal.controller.ControllerErrorHandler;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@Tag("core")
class SecuredAspectTest {
   @Mock
   private DataSourceRegistry dataSourceRegistry;
   @Mock
   private ComponentAuthorizationService componentAuthorizationService;
   @Mock
   private AnalyticRepository repletRepository;
   @Mock
   private HttpServletRequest request;

   private SecuredAspect aspect;
   private MockedStatic<SUtil> sUtilMock;

   @BeforeEach
   void setUp() {
      aspect = new SecuredAspect(dataSourceRegistry, componentAuthorizationService);
      sUtilMock = mockStatic(SUtil.class);
      sUtilMock.when(SUtil::getRepletRepository).thenReturn(repletRepository);
      lenient().when(request.getRequestURI()).thenReturn("/api/portal/secured-resource");
      RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
   }

   @AfterEach
   void tearDown() {
      RequestContextHolder.resetRequestAttributes();
      sUtilMock.close();
   }

   private ProceedingJoinPoint joinPointFor(String methodName, Principal user) throws Exception {
      Method method = SecuredFixture.class.getMethod(methodName, Principal.class);
      MethodSignature signature = mock(MethodSignature.class);
      when(signature.getMethod()).thenReturn(method);
      ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
      when(joinPoint.getSignature()).thenReturn(signature);
      lenient().when(joinPoint.getArgs()).thenReturn(new Object[] { user });
      return joinPoint;
   }

   // ── scenario 1: denied access throws java.lang.SecurityException, not the checked type ──

   @Test
   void deniedAccess_throwsUncheckedSecurityException_notCheckedType() throws Throwable {
      when(repletRepository.checkPermission(any(), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ))).thenReturn(false);
      Principal user = () -> "alice";
      ProceedingJoinPoint joinPoint = joinPointFor("securedMethod", user);

      java.lang.SecurityException thrown = assertThrows(java.lang.SecurityException.class,
         () -> aspect.authorize(joinPoint),
         "denied @Secured access must throw java.lang.SecurityException (a RuntimeException), " +
            "not the checked inetsoft.sree.security.SecurityException -- otherwise Spring AOP " +
            "wraps it in UndeclaredThrowableException and ControllerErrorHandler never matches it");

      assertInstanceOf(SecuredAccessDeniedException.class, thrown,
         "the denial is a java.lang.SecurityException subclass carrying the refused permission");
      verify(joinPoint, never()).proceed();
   }

   // ── scenario: allowed access proceeds normally (regression guard for the main path) ──

   @Test
   void allowedAccess_proceeds() throws Throwable {
      when(repletRepository.checkPermission(any(), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ))).thenReturn(true);
      Principal user = () -> "alice";
      ProceedingJoinPoint joinPoint = joinPointFor("securedMethod", user);

      assertDoesNotThrow(() -> aspect.authorize(joinPoint));
      verify(joinPoint).proceed();
   }

   // ── Bug #77270: no thread-bound request (e.g. a @ClusterProxyMethod run on a remote node) ──

   @Test
   void noRequestBound_permissionUserAllowed_proceeds() throws Throwable {
      RequestContextHolder.resetRequestAttributes();
      Principal user = () -> "alice";
      when(repletRepository.checkPermission(same(user), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ))).thenReturn(true);
      ProceedingJoinPoint joinPoint = joinPointFor("securedMethod", user);

      assertDoesNotThrow(() -> aspect.authorize(joinPoint),
         "with no request bound the @PermissionUser principal must be checked instead of " +
            "failing with IllegalStateException: No thread-bound request found");
      verify(joinPoint).proceed();
   }

   @Test
   void noRequestBound_permissionUserDenied_throwsSecurityException() throws Throwable {
      RequestContextHolder.resetRequestAttributes();
      Principal user = () -> "alice";
      when(repletRepository.checkPermission(same(user), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ))).thenReturn(false);
      ProceedingJoinPoint joinPoint = joinPointFor("securedMethod", user);

      java.lang.SecurityException thrown = assertThrows(java.lang.SecurityException.class,
         () -> aspect.authorize(joinPoint));

      assertTrue(thrown.getMessage().contains(SecuredFixture.class.getName() + ".securedMethod"),
         "the method description replaces the request URI in the denial message: " +
            thrown.getMessage());
      verify(joinPoint, never()).proceed();
   }

   @Test
   void noRequestBound_noPermissionUser_deniedWithNullUser() throws Throwable {
      RequestContextHolder.resetRequestAttributes();
      Principal user = () -> "alice";
      ProceedingJoinPoint joinPoint = joinPointFor("unannotatedUserMethod", user);

      assertThrows(java.lang.SecurityException.class, () -> aspect.authorize(joinPoint),
         "with no request and no @PermissionUser there is no principal to check, so access " +
            "must be denied through the normal path rather than an IllegalStateException");
      verify(repletRepository).checkPermission(isNull(), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ));
      verify(joinPoint, never()).proceed();
   }

   @Test
   void requestBound_noPermissionUser_usesRequestPrincipal() throws Throwable {
      Principal requestUser = () -> "bob";
      when(request.getUserPrincipal()).thenReturn(requestUser);
      when(repletRepository.checkPermission(same(requestUser), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ))).thenReturn(true);
      ProceedingJoinPoint joinPoint = joinPointFor("unannotatedUserMethod", () -> "alice");

      assertDoesNotThrow(() -> aspect.authorize(joinPoint));
      verify(joinPoint).proceed();
   }

   // ── scenario 2: ControllerErrorHandler maps BOTH exception types to 403, not 500 ──

   @Test
   void controllerErrorHandler_mapsUncheckedSecurityExceptionTo403() {
      ControllerErrorHandler handler = new ControllerErrorHandler(mock(LogManager.class));

      ResponseEntity<Map<String, String>> response =
         handler.handleSecurityException(new java.lang.SecurityException("denied"));

      assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
   }

   @Test
   void controllerErrorHandler_mapsCheckedSecurityExceptionTo403() {
      ControllerErrorHandler handler = new ControllerErrorHandler(mock(LogManager.class));

      ResponseEntity<Map<String, String>> response =
         handler.handleSecurityException(new inetsoft.sree.security.SecurityException("denied"));

      assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(),
         "the checked type stays handled too, in case any other code path still throws it directly");
   }

   // ── the refused permission travels with the denial ──

   private ProceedingJoinPoint pathJoinPointFor(String methodName, String path, Principal user)
      throws Exception
   {
      Method method = SecuredFixture.class.getMethod(methodName, String.class, Principal.class);
      MethodSignature signature = mock(MethodSignature.class);
      when(signature.getMethod()).thenReturn(method);
      ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
      when(joinPoint.getSignature()).thenReturn(signature);
      lenient().when(joinPoint.getArgs()).thenReturn(new Object[] { path, user });
      return joinPoint;
   }

   @Test
   void deniedPathPermission_carriesTypeFailingActionAndTheCallersPath() throws Throwable {
      Principal user = () -> "alice";
      when(repletRepository.checkPermission(any(), eq(ResourceType.DATA_SOURCE),
         eq("db"), eq(ResourceAction.READ))).thenReturn(true);
      when(repletRepository.checkPermission(any(), eq(ResourceType.DATA_SOURCE),
         eq("db"), eq(ResourceAction.WRITE))).thenReturn(false);
      ProceedingJoinPoint joinPoint = pathJoinPointFor("readWriteDataSource", "db", user);

      SecuredAccessDeniedException thrown = assertThrows(SecuredAccessDeniedException.class,
         () -> aspect.authorize(joinPoint));

      assertEquals(ResourceType.DATA_SOURCE, thrown.getResourceType());
      assertEquals(ResourceAction.WRITE, thrown.getAction(),
         "the action that failed, not the first one the annotation lists");
      assertEquals("db", thrown.getPermissionPath());
      assertTrue(thrown.getMessage().startsWith("Unauthorized access to resource \""),
         "the message is unchanged for every other handler: " + thrown.getMessage());
      verify(joinPoint, never()).proceed();
   }

   @Test
   void deniedDataSourcePermission_carriesThePathBeforeTheRegistryNameMapping() throws Throwable {
      Principal user = () -> "alice";
      when(dataSourceRegistry.getDataSourceFullNames()).thenReturn(new String[] { "Folder/DB" });
      when(repletRepository.checkPermission(any(), eq(ResourceType.DATA_SOURCE),
         eq("Folder/DB::conn"), any(ResourceAction.class))).thenReturn(false);
      ProceedingJoinPoint joinPoint = pathJoinPointFor("readDataSource", "Folder/DB/conn", user);

      SecuredAccessDeniedException thrown = assertThrows(SecuredAccessDeniedException.class,
         () -> aspect.authorize(joinPoint));

      assertEquals("Folder/DB/conn", thrown.getPermissionPath(),
         "the value the caller sent, not the mapped registry name Folder/DB::conn");
      assertEquals(ResourceAction.READ, thrown.getAction());
   }

   @Test
   void deniedWithSeveralPermissions_carriesNoDetail() throws Throwable {
      Principal user = () -> "alice";
      when(repletRepository.checkPermission(any(), any(ResourceType.class), anyString(),
         any(ResourceAction.class))).thenReturn(false);
      ProceedingJoinPoint joinPoint = pathJoinPointFor("eitherOfTwo", "db", user);

      SecuredAccessDeniedException thrown = assertThrows(SecuredAccessDeniedException.class,
         () -> aspect.authorize(joinPoint));

      assertNull(thrown.getResourceType(), "an OR denial cannot say which permission is missing");
      assertNull(thrown.getAction());
      assertNull(thrown.getPermissionPath());
   }

   @Test
   void deniedWithAFixedResource_carriesNoDetail() throws Throwable {
      when(repletRepository.checkPermission(any(), eq(ResourceType.REPORT),
         eq("secured-resource"), eq(ResourceAction.READ))).thenReturn(false);
      ProceedingJoinPoint joinPoint = joinPointFor("securedMethod", () -> "alice");

      SecuredAccessDeniedException thrown = assertThrows(SecuredAccessDeniedException.class,
         () -> aspect.authorize(joinPoint));

      assertNull(thrown.getResourceType());
      assertNull(thrown.getAction());
   }

   @Test
   void deniedWhenTheCheckCannotBeEvaluated_carriesNoDetail() throws Throwable {
      Principal user = () -> "alice";
      when(repletRepository.checkPermission(any(), any(ResourceType.class), anyString(),
         any(ResourceAction.class))).thenThrow(new RuntimeException("provider down"));
      ProceedingJoinPoint joinPoint = pathJoinPointFor("readDataSource", "db", user);

      SecuredAccessDeniedException thrown = assertThrows(SecuredAccessDeniedException.class,
         () -> aspect.authorize(joinPoint));

      assertNull(thrown.getAction(), "an unknown failing action is not guessed");
   }

   // ── fixture ──────────────────────────────────────────────────────────────

   private static final class SecuredFixture {
      @Secured({
         @RequiredPermission(resourceType = ResourceType.DATA_SOURCE,
            actions = { ResourceAction.READ, ResourceAction.WRITE })
      })
      public void readWriteDataSource(@PermissionPath String path,
                                      @PermissionUser Principal user)
      {
      }

      @Secured({
         @RequiredPermission(resourceType = ResourceType.DATA_SOURCE, actions = ResourceAction.READ)
      })
      public void readDataSource(@PermissionPath String path, @PermissionUser Principal user) {
      }

      @Secured(value = {
         @RequiredPermission(resourceType = ResourceType.DATA_SOURCE, actions = ResourceAction.READ),
         @RequiredPermission(resourceType = ResourceType.DATA_SOURCE_FOLDER,
            actions = ResourceAction.READ)
      }, operator = "OR")
      public void eitherOfTwo(@PermissionPath String path, @PermissionUser Principal user) {
      }

      @Secured({
         @RequiredPermission(resourceType = ResourceType.REPORT, resource = "secured-resource",
            actions = ResourceAction.READ)
      })
      public void securedMethod(@PermissionUser Principal user) {
      }

      @Secured({
         @RequiredPermission(resourceType = ResourceType.REPORT, resource = "secured-resource",
            actions = ResourceAction.READ)
      })
      public void unannotatedUserMethod(Principal user) {
      }
   }
}
