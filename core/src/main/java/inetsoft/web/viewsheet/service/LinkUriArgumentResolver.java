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
package inetsoft.web.viewsheet.service;

import inetsoft.sree.SreeEnv;
import inetsoft.web.messaging.MessageAttributes;
import inetsoft.web.messaging.MessageContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Class that handles endpoint method arguments that are annotated with {@link LinkUri}.
 */
public class LinkUriArgumentResolver implements
   org.springframework.messaging.handler.invocation.HandlerMethodArgumentResolver,
   org.springframework.web.method.support.HandlerMethodArgumentResolver
{
   @Override
   public boolean supportsParameter(MethodParameter parameter) {
      return parameter.hasParameterAnnotation(LinkUri.class);
   }

   @Override
   public Object resolveArgument(MethodParameter parameter, Message<?> message) {
      MessageAttributes attributes = MessageContextHolder.currentMessageAttributes();
      StompHeaderAccessor headerAccessor = attributes.getHeaderAccessor();
      return headerAccessor.getSessionAttributes().get("viewsheetLinkUri");
   }

   @Override
   public Object resolveArgument(MethodParameter parameter,
                                 ModelAndViewContainer mavContainer,
                                 NativeWebRequest request,
                                 WebDataBinderFactory binderFactory)
   {
      return getLinkUri(request.getNativeRequest(HttpServletRequest.class));
   }

   /**
    * Constructs the link URI for a given request.
    *
    * @param request the HTTP request object.
    *
    * @return the link URI.
    */
   public static String getLinkUri(HttpServletRequest request) {
      String linkUri = null;
      String requestScheme = getRequestScheme(request);

      if(linkUri == null) {
         linkUri = getRemoteUri(request);
      }

      if(linkUri == null) {
         linkUri = SreeEnv.getProperty("replet.repository.servlet");
      }

      if(linkUri == null || linkUri.isEmpty()) {
         linkUri = buildLinkUri(request, requestScheme);
      }

      if(linkUri.startsWith("//")) {
         linkUri = requestScheme + ":" + linkUri;
      }

      if(linkUri.startsWith("/")) {
         StringBuilder prefix = new StringBuilder();
         prefix.append(requestScheme).append("://").append(request.getServerName());
         int port = request.getServerPort();

         if(port != 80 && port != 443) {
            prefix.append(':').append(port);
         }

         linkUri = prefix + linkUri;
      }

      if(!linkUri.endsWith("/")) {
         linkUri = linkUri + "/";
      }

      return linkUri;
   }

   /**
    * Transforms the requested URI to use the proper URI prefix.
    *
    * @param request the HTTP request object.
    *
    * @return the transformed URI.
    */
   public static String transformUri(HttpServletRequest request) {
      String baseUri = getLinkUri(request);
      StringBuilder remainingPath = new StringBuilder().append(request.getServletPath());

      if(request.getPathInfo() != null) {
         remainingPath.append(request.getPathInfo());
      }

      if(remainingPath.length() > 0 && remainingPath.charAt(0) == '/') {
         return baseUri + remainingPath.substring(1);
      }

      return baseUri + remainingPath;
   }

   /**
    * Gets the context path as the browser sees it: the path a gateway adds in front of this
    * application (from the X-Inetsoft-Remote-Uri header) followed by the servlet context path.
    * Use it to build URLs that are sent to the browser, never to match request paths. Without the
    * header, or if its path is not a plain absolute path, this is the servlet context path.
    *
    * @param request the HTTP request object.
    *
    * @return the public context path, without a trailing slash.
    */
   public static String getPublicContextPath(HttpServletRequest request) {
      return getRemotePath(request.getHeader(REMOTE_URI_HEADER)) + request.getContextPath();
   }

   /**
    * Gets the raw path of the remote URI, or an empty string if there is none or it is not safe to
    * put at the start of a redirect.
    */
   private static String getRemotePath(String remoteUri) {
      if(remoteUri == null) {
         return "";
      }

      String path;

      try {
         path = new URI(remoteUri).getRawPath();
      }
      catch(URISyntaxException e) {
         return "";
      }

      if(path == null) {
         return "";
      }

      if(path.endsWith("/")) {
         path = path.substring(0, path.length() - 1);
      }

      if(path.isEmpty()) {
         return "";
      }

      String[] segments = path.split("/", -1);

      if(!segments[0].isEmpty()) {
         return "";
      }

      for(int i = 1; i < segments.length; i++) {
         // browsers also treat %2e as a dot segment
         String decodedDots = segments[i].replace("%2e", ".").replace("%2E", ".");

         if(!PATH_SEGMENT.matcher(segments[i]).matches() || ".".equals(decodedDots) ||
            "..".equals(decodedDots))
         {
            return "";
         }
      }

      return path;
   }

   private static String getRemoteUri(HttpServletRequest request) {
      String remoteUri = request.getHeader(REMOTE_URI_HEADER);

      if(remoteUri != null) {
         StringBuilder uri = new StringBuilder();

         if(remoteUri.endsWith("/")) {
            uri.append(remoteUri, 0, remoteUri.length() - 1);
         }
         else {
            uri.append(remoteUri);
         }

         uri.append(request.getContextPath()).append('/');
         return uri.toString();
      }

      return null;
   }

   /**
    * The scheme is derived from {@code request.getScheme()}, which reflects the value of
    * X-Forwarded-Proto only when the connecting peer is a trusted proxy (see Tomcat's
    * RemoteIpValve, configured via server.forward-headers-strategy=native). This must not read
    * the forwarded header directly, since that would bypass the trusted-proxy check.
    */
   private static String getRequestScheme(HttpServletRequest request) {
      return request.getScheme();
   }

   /**
    * The host is derived from {@code request.getServerName()}, which reflects the value of
    * X-Forwarded-Host only when the connecting peer is a trusted proxy (see Tomcat's
    * RemoteIpValve, configured via server.forward-headers-strategy=native). This must not read
    * the forwarded header directly, since that would bypass the trusted-proxy check.
    */
   public static String getRequestHost(HttpServletRequest request) {
      String host = request.getServerName();
      int port = request.getServerPort();

      if(port != 80 && port != 443) {
         host = host + ":" + port;
      }

      return host;
   }

   private static String buildLinkUri(HttpServletRequest request, String requestScheme) {
      return requestScheme + "://" + getRequestHost(request) + request.getContextPath() + "/";
   }

   private static final String REMOTE_URI_HEADER = "X-Inetsoft-Remote-Uri";
   // the characters RFC 3986 allows in a path segment
   private static final Pattern PATH_SEGMENT =
      Pattern.compile("[A-Za-z0-9._~!$&'()*+,;=:@%-]+");
}
