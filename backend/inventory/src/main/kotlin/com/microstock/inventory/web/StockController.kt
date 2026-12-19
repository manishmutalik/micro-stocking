// Stock views, photos, transfers and return requests. Module: inventory (module 3).
// Rules: BRP-03 (stock straight from the ledger), INV-01, OPS-01, IDN-03.

package com.microstock.inventory.web

import com.microstock.inventory.application.BrandStockService
import com.microstock.inventory.application.BrandStockView
import com.microstock.inventory.application.PhotoService
import com.microstock.inventory.application.PhotoView
import com.microstock.inventory.application.ReturnRequestInput
import com.microstock.inventory.application.ReturnRequestView
import com.microstock.inventory.application.TransferInput
import com.microstock.inventory.application.TransferService
import com.microstock.inventory.application.TransferView
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.BrandId
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

/** Stock endpoints. */
@RestController
@RequestMapping("/api/v1")
class StockController(
    private val brandStock: BrandStockService,
    private val photos: PhotoService,
    private val transfers: TransferService,
) {
    /** BRP-03: a brand's stock by SKU, area, stockist and batch, read from the ledger now. */
    @GetMapping("/brands/{brandId}/stock")
    fun brandStock(
        @PathVariable brandId: UUID,
    ): ResponseEntity<BrandStockView> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(brandStock.stock(CurrentUser.require(), BrandId(brandId)))

    /** Uploads a stock photo (stockist or ops) and returns its key for a receive, count or transfer. */
    @PostMapping("/stock-photos", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    fun uploadPhoto(
        @RequestPart("file") file: MultipartFile,
    ): PhotoView = photos.upload(CurrentUser.require(), file.contentType ?: "", file.bytes)

    /** Shows a stock photo (ops, or the stockist who took it). Path: `/stock-photos/{key}`. */
    @GetMapping("/stock-photos/**")
    fun photo(request: HttpServletRequest): ResponseEntity<ByteArray> {
        val key = request.requestURI.substringAfter("/stock-photos/")
        val (bytes, type) = photos.read(CurrentUser.require(), key)
        return ResponseEntity
            .ok()
            .contentType(MediaType.parseMediaType(type))
            .cacheControl(CacheControl.noStore())
            .body(bytes)
    }

    /** Ops move stock to another stockist or back to the brand (OPS-01: reason + audit; INV-01: photo). */
    @PostMapping("/transfers")
    fun transfer(
        @RequestBody body: TransferInput,
    ): TransferView = transfers.transfer(CurrentUser.require(), body)

    /** A brand asks for stock to be sent back. */
    @PostMapping("/brands/{brandId}/return-requests")
    @ResponseStatus(HttpStatus.CREATED)
    fun requestReturn(
        @PathVariable brandId: UUID,
        @RequestBody body: ReturnRequestInput,
    ): ReturnRequestView = transfers.requestReturn(CurrentUser.require(), BrandId(brandId), body)

    /** A brand's return requests. */
    @GetMapping("/brands/{brandId}/return-requests")
    fun brandReturnRequests(
        @PathVariable brandId: UUID,
    ): List<ReturnRequestView> = transfers.returnRequests(CurrentUser.require(), BrandId(brandId))

    /** Every open return request (ops). */
    @GetMapping("/return-requests")
    fun openReturnRequests(): List<ReturnRequestView> = transfers.returnRequests(CurrentUser.require(), null)
}
