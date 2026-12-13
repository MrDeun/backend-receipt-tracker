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
import org.example.model.CouponPage
import org.example.model.CouponRequest
import org.example.support.notFound

internal fun Route.couponStoreRoutes(deps: AppDependencies) {
    route("/coupons") {
        get {
            val storeId = call.storeIdParam()
            deps.stores.find(storeId)
                ?: notFound("store_not_found", "Store $storeId does not exist")

            val (limit, offset) = call.pagination(deps.config)
            val status = call.couponStatusParam()
            val total = deps.coupons.count(storeId, status)
            val items = deps.coupons.list(storeId, status, limit, offset)
            call.respond(CouponPage(items = items, total = total, limit = limit, offset = offset))
        }
        post {
            val storeId = call.storeIdParam()
            val request = call.receive<CouponRequest>()
            call.respond(HttpStatusCode.Created, deps.coupons.create(storeId, request))
        }
    }
}

internal fun Route.couponRoutes(deps: AppDependencies) {
    route("/coupons/{couponId}") {
        get {
            val id = call.couponIdParam()
            call.respond(
                deps.coupons.find(id)
                    ?: notFound("coupon_not_found", "Coupon $id does not exist"),
            )
        }
        put {
            val id = call.couponIdParam()
            val request = call.receive<CouponRequest>()
            call.respond(
                deps.coupons.update(id, request)
                    ?: notFound("coupon_not_found", "Coupon $id does not exist"),
            )
        }
        delete {
            val id = call.couponIdParam()
            if (deps.coupons.delete(id)) {
                call.respond(HttpStatusCode.NoContent)
            } else {
                notFound("coupon_not_found", "Coupon $id does not exist")
            }
        }
        post("/use") {
            val id = call.couponIdParam()
            call.respond(
                deps.coupons.markUsed(id)
                    ?: notFound("coupon_not_found", "Coupon $id does not exist"),
            )
        }
    }
}
