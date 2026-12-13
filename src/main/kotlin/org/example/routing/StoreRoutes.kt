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
import org.example.model.StoreList
import org.example.model.StoreRequest
import org.example.support.notFound

internal fun Route.storeRoutes(deps: AppDependencies) {
    route("/stores") {
        get {
            call.respond(StoreList(deps.stores.list()))
        }
        post {
            val request = call.receive<StoreRequest>()
            call.respond(HttpStatusCode.Created, deps.stores.create(request))
        }
        route("/{storeId}") {
            get {
                val id = call.storeIdParam()
                call.respond(
                    deps.stores.find(id)
                        ?: notFound("store_not_found", "Store $id does not exist"),
                )
            }
            put {
                val id = call.storeIdParam()
                val request = call.receive<StoreRequest>()
                call.respond(
                    deps.stores.update(id, request)
                        ?: notFound("store_not_found", "Store $id does not exist"),
                )
            }
            delete {
                val id = call.storeIdParam()
                if (deps.stores.delete(id)) {
                    call.respond(HttpStatusCode.NoContent)
                } else {
                    notFound("store_not_found", "Store $id does not exist")
                }
            }
            receiptStoreRoutes(deps)
            couponStoreRoutes(deps)
        }
    }
}
