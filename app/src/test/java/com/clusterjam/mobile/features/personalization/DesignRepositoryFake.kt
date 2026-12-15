package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.features.personalization.domain.*

internal class DesignRepositoryFake : PersonalizationRepository {
    var document = Designs.design
    var templateValue = Designs.template
    var writes = 0
    var copies = 0
    var purchaseWrites = 0
    var purchaseWrite: suspend (DesignContent) -> Result<DesignRevision> = { content ->
        Result.success(
            DesignRevision(
                document.copy(
                    id = Designs.fileId,
                    variantId = content.variantId,
                    templateId = content.templateId,
                    status = DesignStatus.BORRADOR,
                    applications = content.applications,
                ),
                Designs.newTag,
            ),
        )
    }
    var uploads = 0
    var previewReads = 0
    var templatePage: suspend (String?) -> Result<DesignPage<TemplateHeader>> = {
        Result.success(DesignPage(listOf(TemplateHeader(templateValue.id, Designs.product, 1, 1))))
    }
    var printPage: suspend (String?) -> Result<DesignPage<PrintArtwork>> = {
        Result.success(DesignPage(listOf(Designs.print)))
    }
    var designPage: suspend (String?) -> Result<DesignPage<SavedDesign>> = {
        Result.success(DesignPage(listOf(document)))
    }
    var read: suspend () -> Result<DesignRevision> = {
        Result.success(DesignRevision(document, Designs.etag))
    }
    var readTemplate: suspend (String) -> Result<DesignTemplate> = { Result.success(templateValue) }
    var readTemplateOptions: (suspend (String, Int) -> Result<List<DesignTemplate>>)? = null
    var write: suspend (DesignContent) -> Result<DesignRevision> = { content ->
        document =
            document.copy(version = document.version + 1, applications = content.applications)
        Result.success(DesignRevision(document, Designs.newTag))
    }
    var copyResult: suspend () -> Result<DesignRevision> = {
        Result.success(
            DesignRevision(
                document.copy(id = Designs.fileId, status = DesignStatus.BORRADOR),
                Designs.newTag,
            ),
        )
    }
    var uploadResult: suspend () -> Result<OriginalImage> = {
        Result.success(OriginalImage(Designs.fileId, Designs.owner, 100, 100))
    }
    var previewResult: suspend () -> Result<DesignPreviews> = {
        Result.success(
            DesignPreviews(document.id, document.version, true, Designs.fileId, Designs.fileId),
        )
    }
    var analysisResult: suspend () -> Result<DesignAnalysis> = {
        Result.success(DesignAnalysis(document.id, document.version, 1000, listOf("SUFFICIENT")))
    }
    val imageRequests = mutableListOf<String>()

    override suspend fun templateOptions(
        productId: String,
        sizeId: Int,
    ): Result<List<DesignTemplate>> =
        readTemplateOptions?.invoke(productId, sizeId) ?: super.templateOptions(productId, sizeId)

    override suspend fun templates(productId: String, sizeId: Int, cursor: String?) =
        templatePage(cursor)

    override suspend fun template(id: String) = readTemplate(id)

    var geometryResult: suspend (DesignSelection) -> Result<ImageGeometry> = {
        Result.success(ImageGeometry(1000, 1000))
    }

    override suspend fun sourceGeometry(selection: DesignSelection) = geometryResult(selection)

    override suspend fun prints(cursor: String?) = printPage(cursor)

    override suspend fun designs(cursor: String?) = designPage(cursor)

    override suspend fun design(id: String) = read()

    override suspend fun create(content: DesignContent): Result<DesignRevision> {
        writes++
        return write(content)
    }

    override suspend fun createPurchase(content: DesignContent): Result<DesignRevision> {
        purchaseWrites++
        return purchaseWrite(content)
    }

    override suspend fun replace(
        id: String,
        etag: String,
        content: DesignContent,
    ): Result<DesignRevision> {
        writes++
        return write(content)
    }

    override suspend fun copy(id: String): Result<DesignRevision> {
        copies++
        return copyResult()
    }

    override suspend fun upload(image: UploadImage): Result<OriginalImage> {
        uploads++
        return uploadResult()
    }

    override suspend fun fileImage(id: String): Result<SignedDesignImage> {
        imageRequests.add(id)
        return Result.success(
            SignedDesignImage(id, "https://images.example.test/$id", Long.MAX_VALUE),
        )
    }

    override suspend fun printImage(print: PrintArtwork) = fileImage(print.thumbnailId)

    override suspend fun previewImage(id: String, side: DesignSide, expectedFileId: String) =
        fileImage(expectedFileId)

    override suspend fun previews(id: String): Result<DesignPreviews> {
        previewReads++
        return previewResult()
    }

    override suspend fun analyze(id: String) = analysisResult()
}
