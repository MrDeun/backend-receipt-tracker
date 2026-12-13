package org.example.routing

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import org.example.model.ReceiptPage
import org.example.model.ReceiptRequest
import org.example.support.normalizeDate
import org.example.support.notFound

internal fun Route.receiptStoreRoutes(deps: AppDependencies) {
    route("/receipts") {
        get {
            val storeId = call.storeIdParam()
            deps.stores.find(storeId)
                ?: notFound("store_not_found", "Store $storeId does not exist")

            val (limit, offset) = call.pagination(deps.config)
            val from = normalizeDate(call.request.queryParameters["from"], "from")
            val to = normalizeDate(call.request.queryParameters["to"], "to")
            val total = deps.receipts.count(storeId, from, to)
            val items = deps.receipts.list(storeId, from, to, limit, offset)
            call.respond(ReceiptPage(items = items, total = total, limit = limit, offset = offset))
        }
        post {
            val storeId = call.storeIdParam()
            val request = call.receive<ReceiptRequest>()
            call.respond(HttpStatusCode.Created, deps.receipts.create(storeId, request))
        }
    }
}

internal fun Route.receiptRoutes(deps: AppDependencies) {
    route("/receipts/{receiptId}") {
        get {
            val id = call.receiptIdParam()
            call.respond(
                deps.receipts.find(id)
                    ?: notFound("receipt_not_found", "Receipt $id does not exist"),
            )
        }
        put {
            val id = call.receiptIdParam()
            val request = call.receive<ReceiptRequest>()
            call.respond(
                deps.receipts.update(id, request)
                    ?: notFound("receipt_not_found", "Receipt $id does not exist"),
            )
        }
        delete {
            val id = call.receiptIdParam()
            if (deps.receipts.delete(id)) {
                call.respond(HttpStatusCode.NoContent)
            } else {
                notFound("receipt_not_found", "Receipt $id does not exist")
            }
        }
    }
}
