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
package inetsoft.web.wiz;

import com.fasterxml.jackson.databind.JsonMappingException;
import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.uql.asset.InvalidDependencyException;
import inetsoft.util.Catalog;
import inetsoft.util.InvalidUserException;
import inetsoft.web.viewsheet.service.ExportInProgressException;
import inetsoft.web.wiz.dispatch.CommandErrorException;
import inetsoft.web.wiz.service.DatasourceNotFoundException;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.UnsupportedDatasourceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps authorization denials from the wiz (AI composer agent) controllers to HTTP 403, mirroring
 * {@code ComposerControllerErrorHandler} for the standard composer. Without this the
 * {@code SecurityException}s thrown by the wiz permission gates would fall through unhandled to
 * {@code GlobalExceptionHandler} — which does not handle {@code SecurityException} — and surface as
 * a generic 500 instead of a 403.
 *
 * <p>Scoped to {@code inetsoft.web.wiz} so it covers every wiz controller. The two controllers in
 * this package that carry their own catch-all {@code @ExceptionHandler(Exception.class)}
 * ({@code WorksheetTableController}, {@code DatasourceMetaApiController}) each declare a more
 * specific local {@code SecurityException} handler, since a local handler takes precedence over a
 * {@code @ControllerAdvice} and their catch-all would otherwise intercept the denial first (as 400).
 */
/*
 * Ordered ahead of every other advice, for the wiz packages only.
 *
 * GlobalExceptionHandler extends ResponseEntityExceptionHandler, which carries a built-in handler
 * for the Spring MVC exceptions -- HttpMessageNotReadableException among them -- and answers with
 * the default empty body. With neither advice ordered, that one won, so a body Jackson could not
 * read came back as a bare 400 no matter what this class said about it.
 *
 * This was invisible to the unit tests: standaloneSetup registers only the advice under test, so
 * the handler looked correct in isolation and did nothing in the running application. Found by
 * calling the tool after the fix and getting the same empty 400 as before.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@ControllerAdvice(basePackages = "inetsoft.web.wiz")
public class WizControllerErrorHandler {
   @ExceptionHandler({ inetsoft.sree.security.SecurityException.class, java.lang.SecurityException.class })
   public ResponseEntity<Map<String, ?>> handleSecurityException(Exception e) {
      LOG.warn("Unauthorized wiz access: {}", e.getMessage());
      WizPermissionDeniedException denied = WizPermissionDeniedException.translate(e);

      if(denied != null) {
         return new ResponseEntity<>(denied.toBody(), null, HttpStatus.FORBIDDEN);
      }

      Map<String, String> payload = new HashMap<>();
      payload.put("error", "Forbidden");
      payload.put("message", Catalog.getCatalog().getString("http.error.unauthorized"));
      return new ResponseEntity<>(payload, null, HttpStatus.FORBIDDEN);
   }

   /**
    * A denial that says what is missing and who can fix it ({@link WizPermissionDeniedException}),
    * answered as 403 with the structured body instead of the content-free one above. The more
    * specific exception type wins over {@link #handleSecurityException}, which it also is a
    * {@code SecurityException} for.
    */
   @ExceptionHandler(WizPermissionDeniedException.class)
   public ResponseEntity<Map<String, Object>> handlePermissionDenied(
      WizPermissionDeniedException e)
   {
      LOG.warn("Wiz permission denied ({})", e.getCode());
      return new ResponseEntity<>(e.toBody(), null, HttpStatus.FORBIDDEN);
   }

   /**
    * The repository refused an action on an entry. It is a {@code MessageException}, which no
    * other handler here takes, so it was answered as a content-free 400 or 500.
    */
   @ExceptionHandler(inetsoft.uql.asset.AssetPermissionException.class)
   public ResponseEntity<Map<String, Object>> handleAssetPermissionDenied(
      inetsoft.uql.asset.AssetPermissionException e)
   {
      WizPermissionDeniedException denied = WizPermissionDeniedException.assetDenied(e);
      LOG.warn("Wiz permission denied ({}, {})", denied.getCode(), e.getAction());
      return new ResponseEntity<>(denied.toBody(), null, HttpStatus.FORBIDDEN);
   }

   // getJDBCDatasource() (MetadataApiService) is called from several wiz controllers/services
   // beyond DatasourceMetaApiController (which has its own local override of this same handler,
   // since a local @ExceptionHandler always wins over this ControllerAdvice — see that class).
   // Catching it here benefits WorksheetAgentController.addBoundTable specifically: that method
   // declares throws Exception with no catch of its own, so an UnsupportedDatasourceException
   // genuinely propagates here and gets the friendly 422.
   //
   // NOT every other getJDBCDatasource caller benefits, though — verify the actual call chain
   // before assuming one does. WorksheetGenerateController.generateWs() and
   // WorksheetTableController.createTables() both wrap their whole service call in their own
   // catch(Exception e) (the latter one layer deeper, inside WorksheetTableService's per-table
   // try/catch) and always return 200 with errorMessage set — this exception never reaches
   // either controller, let alone this advice. Making those paths return a real 422 would mean
   // changing that per-item/per-request error-handling design, not just adding a handler.
   @ExceptionHandler(UnsupportedDatasourceException.class)
   public ResponseEntity<Map<String, String>> handleUnsupportedDatasource(
      UnsupportedDatasourceException e)
   {
      LOG.warn("Unsupported datasource: {} ({})", e.getDatasourceName(), e.getDatasourceType());

      Map<String, String> payload = new HashMap<>();
      payload.put("error", e.getMessage());
      payload.put("datasourceType", e.getDatasourceType());
      return new ResponseEntity<>(payload, null, HttpStatus.UNPROCESSABLE_ENTITY);
   }

   // A datasource name that is not registered. Reaches here from WorksheetAgentController's
   // addBoundTable and named-group attachment lookups, which do not catch it; the other
   // getJDBCDatasource callers handle it themselves (see the comment above). 400 with errorCode
   // matches what add_sql_query answers for the same condition.
   @ExceptionHandler(DatasourceNotFoundException.class)
   public ResponseEntity<Map<String, String>> handleDatasourceNotFound(
      DatasourceNotFoundException e)
   {
      LOG.warn("Datasource not found: {}", e.getDatasourceName());

      Map<String, String> payload = new HashMap<>();
      payload.put("error", e.getMessage());
      payload.put("errorCode", "INVALID_ARGUMENT");
      return new ResponseEntity<>(payload, null, HttpStatus.BAD_REQUEST);
   }

   /**
    * Maps a render that has not finished yet to 503 with its own retry hint, instead of a 500 that
    * tells the caller the opposite.
    *
    * <p>{@code RenderNotReadyException} is not an unexpected failure: {@code ScriptImageService}
    * raises it deliberately, after its own four attempts, to say the graph is still being built and
    * carries the seconds to wait. Unmapped, it fell through to the catch-all, which logged it as
    * "Unexpected error in wiz agent request" and answered with the generic server-bug message — so
    * the caller was told <b>retrying will fail the same way</b> while the exception it came from
    * said <b>retry after 1s</b>. The advice was the exact inverse of the condition.
    *
    * <p>{@code Retry-After} carries the number as a header as well as in the message, since that is
    * what the status code means and a client that honours it needs no message parsing. It is
    * floored at 1: a 0 or negative header is not a shorter wait, it is a value the spec gives no
    * meaning to, and a client that honours it would retry with no delay at all.
    *
    * <p>This is the only handler for the exception. {@code ViewsheetAgentController} carried a
    * local one of its own, which — a local {@code @ExceptionHandler} always winning over a
    * {@code @ControllerAdvice} — meant the two controllers that render answered the same condition
    * with two different bodies. It was removed in favour of this one; {@code errorCode} is kept
    * from it so nothing that read the local shape loses it.
    */
   @ExceptionHandler(RenderNotReadyException.class)
   public ResponseEntity<Map<String, String>> handleRenderNotReady(RenderNotReadyException e) {
      LOG.debug("Wiz render not ready: {}", e.getMessage());

      Map<String, String> payload = new HashMap<>();
      if(e.getSubject() == RenderNotReadyException.Subject.TABLE_REFRESH) {
         payload.put("error", e.getMessage() + ". The datasource read for this table may be " +
            "slow. A refresh restarts the read from scratch, so a repeated call is not " +
            "guaranteed to finish either; this is not a failure of the table itself.");
      }
      else if(e.getSubject() == RenderNotReadyException.Subject.TABLE) {
         payload.put("error", e.getMessage() + ". The table data is still loading - this is " +
            "not a failure, and the same call should succeed once the query has finished.");
      }
      else {
         payload.put("error", e.getMessage() + ". The graph is still being built - this is not a " +
            "failure, and the same call should succeed once it is done. A chart that can never " +
            "produce a graph (no source, a source table that no longer exists, no fields bound) " +
            "is refused with its own error instead, so a wait here is a real wait rather than a " +
            "loop.");
      }

      payload.put("errorCode", "RENDER_NOT_READY");
      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, e.getRetryAfter())));
      return new ResponseEntity<>(payload, headers, HttpStatus.SERVICE_UNAVAILABLE);
   }

   /**
    * Maps a rejected concurrent export of the same runtime viewsheet to 503 with a retry hint,
    * instead of the catch-all's 500 (Bug #77597).
    *
    * <p>{@code VSExportService.beginExport} refuses a second export while another one of the same
    * runtime viewsheet holds the claim (Bug #77227). That other export may be a browser export, or
    * a wiz render that {@code RenderWaitSupport} stopped waiting for but did not cancel. Either way
    * it will finish and release the claim, so this is a wait, not a failure. Unmapped, the
    * exception fell through to the catch-all, which told the caller that retrying will fail the
    * same way.
    *
    * <p>The status, {@code Retry-After} header and body shape match {@link #handleRenderNotReady}.
    * Spring picks the most specific handler in this advice, so this one wins over the catch-all.
    */
   @ExceptionHandler(ExportInProgressException.class)
   public ResponseEntity<Map<String, String>> handleExportInProgress(ExportInProgressException e) {
      LOG.debug("Wiz export rejected, another export of the viewsheet is running: {}",
                e.getMessage());

      Map<String, String> payload = new HashMap<>();

      if(e instanceof inetsoft.web.wiz.service.WizRenderHoldsExportException) {
         payload.put("error", e.getMessage() + " Call get_viewsheet_image again to join that " +
            "render, or retry this export once it has finished. It is not a failure of this " +
            "export.");
      }
      else {
         payload.put("error", e.getMessage() + " Another export or render of this viewsheet is " +
            "still running. This is not a failure: retry after " + EXPORT_IN_PROGRESS_RETRY_AFTER +
            "s, and the same call should succeed once that export is done.");
      }

      payload.put("errorCode", "EXPORT_IN_PROGRESS");
      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(EXPORT_IN_PROGRESS_RETRY_AFTER));
      return new ResponseEntity<>(payload, headers, HttpStatus.SERVICE_UNAVAILABLE);
   }

   /**
    * Maps an input-validation failure to 400 <em>carrying its message</em>.
    *
    * <p>The wiz agent services express every bad-request condition as an
    * {@code IllegalArgumentException} with a caller-facing message — ~75 sites in
    * {@code inetsoft.web.wiz.viewsheet} alone ({@code ViewsheetEditService},
    * {@code PropertyPath}, {@code ConditionVocabulary}, {@code DateComparisonService}, …). Without
    * this handler every one of them fell through as a generic 500 with the message discarded, so a
    * caller saw "Request failed with status code 500" for a fixable bad request and had no way to
    * learn which field was wrong. That made correct validation indistinguishable from a server bug.
    *
    * <p>The message goes in the {@code error} key deliberately: that is the field wiz-services'
    * {@code handleError} extracts, so the text reaches the agent rather than being replaced by a
    * bare status code.
    */
   @ExceptionHandler(IllegalArgumentException.class)
   public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException e) {
      LOG.warn("Invalid wiz request: {}", e.getMessage());

      Map<String, String> payload = new HashMap<>();
      payload.put("error", e.getMessage());
      return new ResponseEntity<>(payload, null, HttpStatus.BAD_REQUEST);
   }

   /**
    * Maps a stale pairing session to 409 with an instruction the agent can act on.
    *
    * <p>When the principal behind a pairing session no longer owns the runtime sheet — the user
    * logged out and back in, or the container restarted and they re-opened the sheet in a new
    * browser session — {@code WorksheetEngine.getSheet} throws {@code InvalidUserException}. It
    * arrived here as a bare 500 HTML page with no message, so an agent saw an opaque server error
    * and its only sensible response was to retry, which fails identically every time.
    *
    * <p>The failure is especially misleading because <em>reads keep working</em>: those resolve the
    * sheet through the pairing lookup, which does not check ownership, while every mutation goes
    * through {@code getSheet} and is refused. So the session reports healthy and renders images
    * right up to the first write.
    *
    * <p>The raw message names two client session ids and nothing else, which tells the agent
    * nothing — hence a rewritten message rather than a passthrough. Kept as its own status so
    * "re-pair" is distinguishable from the 400 that means "fix your input".
    */
   @ExceptionHandler(InvalidUserException.class)
   public ResponseEntity<Map<String, String>> handleInvalidUser(InvalidUserException e) {
      LOG.warn("Pairing session no longer owns the sheet: {}", e.getMessage());

      Map<String, String> payload = new HashMap<>();
      payload.put("error",
                  "This pairing session no longer owns the sheet — the StyleBI login that opened " +
                  "it has been replaced. Ask the user for a fresh pairing code and connect again. " +
                  "Reads may still succeed on this session; writes will not.");
      return new ResponseEntity<>(payload, null, HttpStatus.CONFLICT);
   }

   /**
    * A runtime id that no longer (or never did) exist. The stock message ("Sheet [..] has
    * expired") reached the caller as the generic "StyleBI-side bug ... retrying will fail the same
    * way" 500, which hides that the fix is on the caller's side: reopen the viewsheet.
    */
   @ExceptionHandler(ExpiredSheetException.class)
   public ResponseEntity<Map<String, String>> handleExpiredSheet(ExpiredSheetException e) {
      LOG.warn("Runtime sheet not found: {}", e.getMessage());

      Map<String, String> payload = new HashMap<>();
      payload.put("error", expiredSheetMessage(e));
      return new ResponseEntity<>(payload, null, HttpStatus.NOT_FOUND);
   }

   /** The caller-facing text for {@link #handleExpiredSheet}; shared with controllers that catch. */
   public static String expiredSheetMessage(ExpiredSheetException e) {
      return "Runtime viewsheet '" + e.getId() + "' does not exist or has expired. Reopen or " +
         "recreate the viewsheet and retry with the new runtimeId.";
   }

   /**
    * Maps a capability that is declared but not wired up to 501, carrying its message.
    *
    * <p>Some tools exist ahead of the mechanism they need — {@code set_column_labels} is the
    * first: renaming a header requires a {@code TableDataPath} cell override that is not built
    * yet, and writing the label anywhere else stores it where nothing reads. Such a tool must
    * refuse rather than report a success that did not happen, and the refusal must not arrive as
    * a 500, which reads as a bug and invites a retry that will fail identically.
    *
    * <p>501 says the request was fine and the feature is absent — which is exactly what an agent
    * needs in order to surface a gap instead of working around it.
    */
   @ExceptionHandler(UnsupportedOperationException.class)
   public ResponseEntity<Map<String, String>> handleUnsupported(UnsupportedOperationException e) {
      LOG.warn("Unimplemented wiz capability: {}", e.getMessage());

      Map<String, String> payload = new HashMap<>();
      payload.put("error", e.getMessage());
      return new ResponseEntity<>(payload, null, HttpStatus.NOT_IMPLEMENTED);
   }

   /**
    * Maps a body the converter could not read to 400 <em>saying so</em>.
    *
    * <p>Spring retries an unmatched exception against its cause, so a {@code @JsonCreator} that
    * throws {@code IllegalArgumentException} is already answered with its message by the handler
    * above. A failure raised by <em>Jackson</em> is not: a field given the wrong shape produced a
    * bodyless 400, and the caller saw "Request failed with status code 400" and nothing else —
    * which is indistinguishable from a broken tool, and sends an investigation looking at the
    * server rather than at the request.
    *
    * <p>Jackson's own text is verbose and names internal classes, and its first line does not
    * name the field: the reference chain sits after the first newline. When Jackson reports where
    * it failed, the response therefore names that location itself, as {@code customLookups[0].key}
    * (field names and indexes only, never Java class names). Without a location the first line is
    * passed on.
    */
   @ExceptionHandler(HttpMessageNotReadableException.class)
   public ResponseEntity<Map<String, String>> handleUnreadableBody(
      HttpMessageNotReadableException e)
   {
      LOG.warn("Unreadable wiz request body: {}", e.getMessage());

      Throwable cause = e.getMostSpecificCause();
      String detail = cause == null || cause.getMessage() == null ? "" : cause.getMessage();
      int newline = detail.indexOf('\n');
      detail = newline < 0 ? detail : detail.substring(0, newline);

      if(cause instanceof JsonMappingException) {
         String location = formatJsonPath(((JsonMappingException) cause).getPath());

         if(!location.isEmpty()) {
            detail = "'" + location +
               "' is missing, has the wrong type, or has an unsupported value";
         }
      }

      Map<String, String> payload = new HashMap<>();
      payload.put("error", "The request body could not be read: " + detail);
      return new ResponseEntity<>(payload, null, HttpStatus.BAD_REQUEST);
   }

   /**
    * Formats a Jackson reference path as {@code customLookups[0].key}: field names joined by dots,
    * list indexes in brackets, nothing else.
    */
   private static String formatJsonPath(List<JsonMappingException.Reference> path) {
      StringBuilder buf = new StringBuilder();

      for(JsonMappingException.Reference ref : path) {
         if(ref.getIndex() >= 0) {
            buf.append('[').append(ref.getIndex()).append(']');
         }
         else if(ref.getFieldName() != null) {
            if(buf.length() > 0) {
               buf.append('.');
            }

            buf.append(ref.getFieldName());
         }
      }

      return buf.toString();
   }

   /**
    * Maps a captured composer error to 409, carrying every message.
    *
    * <p>{@code CommandErrorException} extends {@code Exception} and had no handler, so the
    * mechanism this whole feature exists to add — turning a composer ERROR that is only
    * <em>dispatched</em> into something the caller can see — captured the text and then lost it to
    * a generic 500 reading "Internal Server Error". The capture worked; the delivery did not.
    *
    * <p>409 rather than 400 because the request was well-formed and the composer refused it: a
    * conflict with the sheet's state, not a malformed call. {@code getErrors()} is surfaced as its
    * own field as well as joined into {@code error}, since the composer often reports several and
    * joining them alone loses the boundaries.
    */
   @ExceptionHandler(CommandErrorException.class)
   public ResponseEntity<Map<String, Object>> handleCommandError(CommandErrorException e) {
      LOG.warn("Composer reported an error to the wiz agent: {}", e.getMessage());

      Map<String, Object> payload = new HashMap<>();
      payload.put("error", e.getMessage());
      payload.put("errors", e.getErrors());
      return new ResponseEntity<>(payload, null, HttpStatus.CONFLICT);
   }

   /**
    * Maps a refused dependency cycle to 409 carrying the cycle message (Bug #81884).
    *
    * <p>{@code AbstractVSAssembly.checkDependency} throws {@code InvalidDependencyException} when
    * an edit would make assemblies depend on each other (for example a selection list whose measure
    * is a calc field of the same name on the list's table and on an additional table). The refusal
    * is correct product behaviour, but unmapped it reached the catch-all, which told the caller
    * this was a StyleBI-side bug and that retrying would fail the same way, where the native
    * Composer shows "Dependency cycle found!". 409 like the other conflicts with the sheet's state;
    * the edit is rolled back by {@code ViewsheetSessionService.mutate}.
    */
   @ExceptionHandler(InvalidDependencyException.class)
   public ResponseEntity<Map<String, String>> handleInvalidDependency(
      InvalidDependencyException e)
   {
      LOG.warn("Wiz edit refused, dependency cycle: {}", e.getMessage());

      String msg = e.getMessage() == null || e.getMessage().isEmpty() ?
         "Dependency cycle found!" : e.getMessage();
      // the cycle is not in the message, which the native Composer shows as is
      String cycle = e.getCycle().isEmpty() ? "" :
         " Cycle: " + String.join(" -> ", e.getCycle()) + ".";
      Map<String, String> payload = new HashMap<>();
      payload.put("error", msg + cycle + " The edit would make assemblies depend on each other, so it " +
         "was refused and rolled back. Change the binding so that no assembly depends on " +
         "itself, for example use differently named fields or remove the extra table.");
      payload.put("errorCode", "INVALID_DEPENDENCY");
      return new ResponseEntity<>(payload, null, HttpStatus.CONFLICT);
   }

   /**
    * Keeps the status and reason of a {@code ResponseStatusException} (Bug #78347).
    *
    * <p>The controllers in this package use it for their input and permission rejections, but the
    * catch-all below accepts every {@code Exception} and outranks Spring's own
    * {@code ResponseStatusExceptionResolver}, so each of them was answered with a generic 500
    * that discarded the reason and told the caller retrying would fail the same way. The status
    * and any headers the exception carries are passed through, and the reason is sent in the
    * {@code error} key like every other handler here; the status phrase stands in when there is
    * no reason.
    */
   @ExceptionHandler(ResponseStatusException.class)
   public ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException e) {
      LOG.warn("Wiz request rejected with {}: {}", e.getStatusCode(), e.getReason());

      HttpStatusCode status = e.getStatusCode();
      String reason = e.getReason();

      if(reason == null || reason.isEmpty()) {
         HttpStatus known = HttpStatus.resolve(status.value());
         reason = known == null ? status.toString() : known.getReasonPhrase();
      }

      Map<String, String> payload = new HashMap<>();
      payload.put("error", reason);
      return new ResponseEntity<>(payload, e.getHeaders(), status);
   }

   /**
    * Maps any exception none of the handlers above recognize to a plain JSON 500.
    *
    * <p>Without this, an unanticipated exception (an NPE deep in a binding/viewsheet service, for
    * example) fell through to Tomcat's own default HTML error page, which ignores the client's
    * {@code Accept: application/json} header — leaking a raw, multi-KB HTML/stack-trace dump to
    * the calling agent instead of a clean JSON error. Ordered last: Spring dispatches to the most
    * specific matching handler, so this only catches what nothing else already does.
    */
   @ExceptionHandler(Exception.class)
   public ResponseEntity<Map<String, String>> handleUnexpected(Exception e) {
      LOG.error("Unexpected error in wiz agent request", e);

      Map<String, String> payload = new HashMap<>();
      payload.put("error",
                  "An unexpected server error occurred while processing this request. This is a " +
                  "StyleBI-side bug -- it has been logged; retrying will fail the same way.");
      return new ResponseEntity<>(payload, null, HttpStatus.INTERNAL_SERVER_ERROR);
   }

   // Seconds to wait before retrying an export rejected as in progress. The same 2s that
   // ScriptImageService's whole-viewsheet render gives in its own RenderNotReadyException.
   private static final int EXPORT_IN_PROGRESS_RETRY_AFTER = 2;
   private static final Logger LOG = LoggerFactory.getLogger(WizControllerErrorHandler.class);
}
