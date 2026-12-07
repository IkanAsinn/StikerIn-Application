package com.ikanasinn.stikerin.core.sync.api

import java.io.IOException

/** An error answer from the API. Network failures stay plain [IOException]s. */
sealed class ApiException(val code: Int, message: String?) : IOException(message ?: "HTTP $code") {
    class Unauthorized(message: String?) : ApiException(401, message)
    class Forbidden(message: String?) : ApiException(403, message)
    class NotFound(message: String?) : ApiException(404, message)
    class Conflict(message: String?) : ApiException(409, message)
    class QuotaExceeded(message: String?) : ApiException(413, message)
    class BadRequest(message: String?, val errors: List<String>) : ApiException(400, message)
    class Http(code: Int, message: String?) : ApiException(code, message)
}
