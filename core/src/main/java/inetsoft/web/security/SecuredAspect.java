/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.Tool;
import inetsoft.web.admin.authz.ComponentAuthorizationService;
import inetsoft.web.admin.authz.ViewComponent;
import inetsoft.web.admin.content.repository.ResourcePermissionService;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.security.Principal;

/**
 * Aspect used to authorize access to a method annotated with {@link Secured}.
 *
 * @since 12.3
 */
@Component
@Aspect
public class SecuredAspect {
   /**
    * Creates a new instance of <tt>SecuredAspect</tt>.
    */
   @Autowired
   public SecuredAspect(DataSourceRegistry dataSourceRegistry,
                        ComponentAuthorizationService componentAuthorizationService)
   {
      this.dataSourceRegistry = dataSourceRegistry;
      this.componentAuthorizationService = componentAuthorizationService;
   }

   /**
    * Authorizes access to the annotated method.
    *
    * @param joinPoint the method join point.
    *
    * @throws Throwable if the method invocation failed.
    */
   @Around("@annotation(inetsoft.web.security.Secured)")
   public Object authorize(ProceedingJoinPoint joinPoint) throws Throwable {
      MethodSignature signature = (MethodSignature) joinPoint.getSignature();
      Method method = signature.getMethod();
      Secured secured = method.getAnnotation(Secured.class);

      if(secured == null) {
         return joinPoint.proceed();
      }

      // no request is bound when the method runs outside a servlet request, e.g. a
      // @ClusterProxyMethod executed on the key owner's affinity thread
      RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
      HttpServletRequest request = attributes instanceof ServletRequestAttributes servletAttributes ?
         servletAttributes.getRequest() : null;

      Principal user = null;
      IdentityID defaultOwner = null;
      String path = null;
      String uri = request != null ? request.getRequestURI() :
         method.getDeclaringClass().getName() + "." + method.getName();

      Annotation[][] annotations = method.getParameterAnnotations();

      for(int i = 0; i < annotations.length; i++) {
         for(Annotation annotation : annotations[i]) {
            if(annotation instanceof PermissionUser) {
               String expression = ((PermissionUser) annotation).value();

               if(expression.isEmpty()) {
                  user = (Principal) joinPoint.getArgs()[i];
               }
               else {
                  user = evaluateExpression(expression, joinPoint.getArgs()[i], Principal.class);
               }
               break;
            }
            else if(annotation instanceof PermissionOwner) {
               defaultOwner = IdentityID.getIdentityIDFromKey(evaluateExpression(
                  ((PermissionOwner) annotation).value(), joinPoint.getArgs()[i], String.class));
            }
            else if(annotation instanceof PermissionPath) {
               path = evaluateExpression(
                  ((PermissionPath) annotation).value(), joinPoint.getArgs()[i], String.class);
            }
         }
      }

      // the caller's own value, before getDataSourceResourceName maps it to a registry name
      String permissionPath = path;

      // without a request, only an explicit @PermissionUser principal is used, a missing one
      // leaves the user null and the permission check denies access
      if(user == null && request != null) {
         user = request.getUserPrincipal();
      }

      if(defaultOwner == null && user != null) {
         defaultOwner = IdentityID.getIdentityIDFromKey(user.getName());
      }

      String operator = secured.operator().toUpperCase();

      if(!operator.equals("AND") && !operator.equals("OR")) {
         throw new IllegalArgumentException(
            "Invalid @Secured operator \"" + secured.operator() + "\": must be \"AND\" or \"OR\" (case-insensitive)");
      }

      boolean orOperator = operator.equals("OR");
      boolean check = false;

      for(RequiredPermission permission : secured.value()) {
         if(permission.resource().isEmpty()) {
            ResourceType resourceType = permission.resourceType();

            if(resourceType == ResourceType.REPORT && permission.type() == AssetEntry.Type.REPLET) {
               String resource = path;

               if(permission.scope() == AssetRepository.USER_SCOPE) {
                  resource = Tool.MY_DASHBOARD + "/" + resource;
               }

               check = checkPermission(permission.resourceType(), resource, permission.actions(), user);

               if(orOperator && check || !orOperator && !check) {
                  break;
               }
            }
            else if(resourceType == ResourceType.REPORT ||
               resourceType == ResourceType.VIEWSHEET ||
               resourceType == ResourceType.WORKSHEET)
            {
               AssetEntry entry;

               if(permission.scope() == AssetRepository.USER_SCOPE) {
                  IdentityID owner = IdentityID.getIdentityIDFromKey(permission.owner());

                  if(owner.name.isEmpty()) {
                     owner = defaultOwner;
                  }

                  entry = new AssetEntry(
                     AssetRepository.USER_SCOPE, permission.type(), path, owner);
               }
               else {
                  entry = new AssetEntry(
                     permission.scope(), permission.type(), path, null);
               }

               check = checkAssetPermission(entry, permission.actions(), user);
            }
            else if(path != null) {
               if(resourceType == ResourceType.DATA_SOURCE) {
                  path = ResourcePermissionService.getDataSourceResourceName(path, dataSourceRegistry);
               }

               check = checkPermission(permission.resourceType(), path, permission.actions(), user);

               if(orOperator && check || !orOperator && !check) {
                  break;
               }
            }
            else {
               throw new IllegalStateException(
                  "No permission path or resource specified in secured annotation");
            }
         }
         else {
            check = checkPermission(permission.resourceType(), permission.resource(), permission.actions(), user);

            if(check && permission.resourceType() == ResourceType.EM_COMPONENT) {
               check = isComponentAccessible(permission.resource(), user);
            }

            if(orOperator && check || !orOperator && !check) {
               break;
            }
         }
      }

      if(!check) {
         String message = "Unauthorized access to resource \"" + uri + "\" by user " + user;
         SecuredAccessDeniedException denied = null;

         // detail only when unambiguous: one permission, checked against the caller's path
         if(secured.value().length == 1 && secured.value()[0].resource().isEmpty() &&
            permissionPath != null)
         {
            RequiredPermission permission = secured.value()[0];
            ResourceType type = permission.resourceType();

            if(type != ResourceType.REPORT && type != ResourceType.VIEWSHEET &&
               type != ResourceType.WORKSHEET)
            {
               ResourceAction action = firstDeniedAction(type, path, permission.actions(), user);

               if(action != null) {
                  denied = new SecuredAccessDeniedException(
                     message, type, action, permissionPath);
               }
            }
         }

         throw denied != null ? denied : new SecuredAccessDeniedException(message);
      }

      return joinPoint.proceed();
   }

   private <T> T evaluateExpression(String expression, Object argument, Class<T> type) {
      if(expression == null || expression.isEmpty()) {
         return type.cast(argument);
      }
      else {
         StandardEvaluationContext context = new StandardEvaluationContext(argument);
         Expression expr = expressionParser.parseExpression(expression);
         return expr.getValue(context, type);
      }
   }

   private boolean checkPermission(ResourceType type, String resource, ResourceAction[] actions, Principal user) {
      boolean result = true;

      try {
         AnalyticRepository repository = SUtil.getRepletRepository();

         for(ResourceAction action : actions) {
            if(!repository.checkPermission(user, type, resource, action)) {
               result = false;
               break;
            }
         }
      }
      catch(Exception ignore) {
         result = false;
      }

      return result;
   }

   /**
    * Gets the first action the user is refused, or null when none is or the check cannot be
    * evaluated.
    */
   private ResourceAction firstDeniedAction(ResourceType type, String resource,
                                            ResourceAction[] actions, Principal user)
   {
      try {
         AnalyticRepository repository = SUtil.getRepletRepository();

         for(ResourceAction action : actions) {
            if(!repository.checkPermission(user, type, resource, action)) {
               return action;
            }
         }
      }
      catch(Exception ignore) {
         // the detail is optional
      }

      return null;
   }

   private boolean checkAssetPermission(AssetEntry entry, ResourceAction[] actions,
                                        Principal user)
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      boolean result = true;

      try {
         for(ResourceAction action : actions) {
            repository.checkAssetPermission(user, entry, action);
         }
      }
      catch(Exception ignore) {
         result = false;
      }

      return result;
   }

   private boolean isComponentAccessible(String resource, Principal user) {
      ViewComponent component = componentAuthorizationService.getComponent(resource);

      if(component == null) {
         LOG.warn("EM component '{}' not found in view-components.json; defaulting to deny. " +
                  "Check for a misspelled or unregistered @Secured resource path.", resource);
         return false;
      }

      if(!SUtil.isMultiTenant()) {
         return !component.requiresMultiTenancy();
      }

      return !component.hiddenForMultiTenancy() ||
         OrganizationManager.getInstance().isSiteAdmin(user);
   }

   private final SpelExpressionParser expressionParser = new SpelExpressionParser();
   private final DataSourceRegistry dataSourceRegistry;
   private final ComponentAuthorizationService componentAuthorizationService;
   private static final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
}
