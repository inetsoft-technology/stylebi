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
package inetsoft.uql.gdata;

import com.google.api.client.googleapis.json.GoogleJsonError;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.*;
import com.google.api.client.json.Json;
import com.google.api.client.util.BackOff;
import com.google.api.client.util.ExponentialBackOff;
import com.google.api.client.util.Sleeper;
import inetsoft.uql.XRepository;
import inetsoft.uql.tabular.oauth.AuthorizationClient;
import inetsoft.uql.tabular.oauth.Tokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

public class GDataRequestInitializer implements HttpRequestInitializer {
   public GDataRequestInitializer(GDataDataSource dataSource, boolean saveTokens) {
      this(dataSource, saveTokens, GDataRequestInitializer::createBackOff, Sleeper.DEFAULT);
   }

   /**
    * @param backOffFactory creates the back-off policy used for the retries of one request.
    * @param sleeper        waits between two attempts; replaced by tests so they never sleep.
    */
   GDataRequestInitializer(GDataDataSource dataSource, boolean saveTokens,
                           Supplier<BackOff> backOffFactory, Sleeper sleeper)
   {
      this.dataSource = dataSource;
      this.saveTokens = saveTokens;
      this.backOffFactory = backOffFactory;
      this.sleeper = sleeper;
   }

   @Override
   public void initialize(HttpRequest request) {
      // Bug #83464, a missing access token needs a refresh as much as an expired one:
      // GDataQuery.getSpreadsheet() moves the expiration ahead when its own refresh fails, and
      // without this the failure would surface as "Access token is not set"
      boolean noAccessToken =
         dataSource.getAccessToken() == null || dataSource.getAccessToken().isEmpty();

      if(noAccessToken ||
         Instant.now().isAfter(Instant.ofEpochMilli(dataSource.getTokenExpiration())))
      {
         if(dataSource.getRefreshToken() == null || dataSource.getRefreshToken().isEmpty()) {
            throw new IllegalStateException("Refresh token is not set");
         }

         Tokens tokens;

         try {
            tokens =
               AuthorizationClient.refresh("google-sheets-picker", dataSource.getRefreshToken(), null);
            dataSource.updateTokens(tokens);
         }
         catch(Exception e) {
            throw new RuntimeException("Failed to refresh the access token", e);
         }

         // Bug #77699, save onto the stored definition, not this runtime instance whose
         // variables may have been replaced with the values of the query
         if(saveTokens && dataSource.getFullName() != null) {
            try {
               XRepository.getRepository().updateDataSourceTokens(
                  dataSource, stored -> ((GDataDataSource) stored).updateTokens(tokens));
            }
            catch(Exception e) {
               LOG.warn("Failed to save data source after refreshing token", e);
            }
         }
      }

      if(dataSource.getAccessToken() == null || dataSource.getAccessToken().isEmpty()) {
         throw new IllegalStateException("Access token is not set");
      }

      request.getHeaders().setAuthorization("Bearer " + dataSource.getAccessToken());

      if(dataSource.getConnectTimeout() > 0) {
         request.setConnectTimeout(dataSource.getConnectTimeout());
      }

      if(dataSource.getReadTimeout() > 0) {
         request.setReadTimeout(dataSource.getReadTimeout());
      }

      request.setUnsuccessfulResponseHandler(
         new RateLimitRetryHandler(backOffFactory.get(), sleeper));
   }

   /**
    * The default back-off: long enough to outlast the per-minute Sheets API quota window (Bug
    * #83465), so a query that hit the quota waits for the window to reset instead of failing.
    */
   static BackOff createBackOff() {
      return new ExponentialBackOff.Builder()
         .setInitialIntervalMillis(1000)
         .setMultiplier(2.0)
         .setMaxIntervalMillis(30000)
         .setMaxElapsedTimeMillis(MAX_RETRY_MILLIS)
         .build();
   }

   /**
    * Determines if a failed response should be retried. Never throws: a failure to inspect the
    * response means "do not retry", not a crash of the request.
    */
   static boolean isRetryable(HttpResponse response) {
      try {
         int status = response.getStatusCode();

         // 429 is the standard rate-limit status and 503 a transient outage; the reason strings
         // that accompany them vary (errors[] or only details[]), so decide by status
         if(status == 429 || status == 503) {
            return true;
         }

         if(!response.isSuccessStatusCode()
            && HttpMediaType.equalsIgnoreParameters(Json.MEDIA_TYPE, response.getContentType())
            && response.getContent() != null)
         {
            GoogleJsonResponseException ex =
               GoogleJsonResponseException.from(GDataRuntime.JSON_FACTORY, response);
            return hasRetryReason(ex.getDetails());
         }
      }
      catch(IOException | RuntimeException e) {
         LOG.warn("Failed to parse response", e);
      }

      return false;
   }

   private static boolean hasRetryReason(GoogleJsonError error) {
      if(error == null) {
         return false;
      }

      if(error.getErrors() != null) {
         for(GoogleJsonError.ErrorInfo info : error.getErrors()) {
            if(info != null && info.getReason() != null && retryErrors.contains(info.getReason())) {
               return true;
            }
         }
      }

      // newer google.rpc style bodies carry the reason only in details[]
      if(error.getDetails() != null) {
         for(GoogleJsonError.Details detail : error.getDetails()) {
            if(detail != null && detail.getReason() != null &&
               retryErrors.contains(detail.getReason()))
            {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Retries a rate-limited/transient failure with back-off, waiting at least as long as the
    * Retry-After header asks.
    */
   private static final class RateLimitRetryHandler implements HttpUnsuccessfulResponseHandler {
      RateLimitRetryHandler(BackOff backOff, Sleeper sleeper) {
         this.backOff = backOff;
         this.sleeper = sleeper;
      }

      @Override
      public boolean handleResponse(HttpRequest request, HttpResponse response,
                                    boolean supportsRetry) throws IOException
      {
         if(!supportsRetry || !isRetryable(response)) {
            return false;
         }

         long millis = backOff.nextBackOffMillis();

         if(millis == BackOff.STOP) {
            return false;
         }

         millis = Math.max(millis, getRetryAfterMillis(response));

         try {
            sleeper.sleep(millis);
         }
         catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
         }

         return true;
      }

      private long getRetryAfterMillis(HttpResponse response) {
         try {
            String value = response.getHeaders().getRetryAfter();

            if(value != null) {
               return Math.min(Long.parseLong(value.trim()) * 1000L, MAX_RETRY_AFTER_MILLIS);
            }
         }
         catch(RuntimeException e) {
            // an HTTP-date or garbage value; the back-off interval is used instead
         }

         return 0L;
      }

      private final BackOff backOff;
      private final Sleeper sleeper;
   }

   private final GDataDataSource dataSource;
   private final boolean saveTokens;
   private final Supplier<BackOff> backOffFactory;
   private final Sleeper sleeper;

   private static final int MAX_RETRY_MILLIS = 75000;
   private static final long MAX_RETRY_AFTER_MILLIS = 60000L;
   private static final Logger LOG = LoggerFactory.getLogger(GDataRequestInitializer.class);
   private static final Set<String> retryErrors = new HashSet<>(Arrays.asList(
      "rateLimitExceeded", "RATE_LIMIT_EXCEEDED", "userRateLimitExceeded", "quotaExceeded",
      "internalServerError", "backendError"));
}
