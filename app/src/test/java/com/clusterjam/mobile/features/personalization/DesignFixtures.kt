package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.features.personalization.domain.*

internal object Designs {
    const val owner = "10000000-0000-4000-8000-000000000001"
    const val product = "10000000-0000-4000-8000-000000000002"
    const val variant = "10000000-0000-4000-8000-000000000003"
    const val templateId = "10000000-0000-4000-8000-000000000004"
    const val zoneId = "10000000-0000-4000-8000-000000000005"
    const val sizeId = "10000000-0000-4000-8000-000000000006"
    const val printId = "10000000-0000-4000-8000-000000000007"
    const val printVersion = "10000000-0000-4000-8000-000000000008"
    const val fileId = "10000000-0000-4000-8000-000000000009"
    const val designId = "10000000-0000-4000-8000-000000000010"
    const val secondZone = "10000000-0000-4000-8000-000000000011"
    const val secondSize = "10000000-0000-4000-8000-000000000012"
    val small = ZoneSize(sizeId, "SMALL", 120.0, 160.0)
    val zone =
        PrintZone(zoneId, "PECHO", DesignSide.FRONT, 150.0, 180.0, 200.0, 260.0, listOf(small))
    val back =
        PrintZone(
            secondZone,
            "ESPALDA",
            DesignSide.BACK,
            150.0,
            150.0,
            200.0,
            260.0,
            listOf(small.copy(id = secondSize)),
        )
    val template =
        DesignTemplate(
            templateId,
            product,
            1,
            1,
            true,
            Dimensions(500.0, 650.0),
            Dimensions(500.0, 650.0),
            listOf(zone, back),
        )
    val print = PrintArtwork(printId, "JAM", printVersion, fileId)
    val selection = DesignSelection(zoneId, sizeId, printVersionId = printVersion)
    val design =
        SavedDesign(
            designId,
            owner,
            variant,
            templateId,
            DesignStatus.BORRADOR,
            1,
            listOf(selection),
            null,
            null,
        )
    val etag = "\"" + "a".repeat(64) + "\""
    val newTag = "\"" + "b".repeat(64) + "\""

    fun json(
        version: Int = 1,
        applications: String =
            """[{"zoneId":"$zoneId","zoneSizeId":"$sizeId","printVersionId":"$printVersion","fileId":null}]""",
    ) =
        """{"id":"$designId","ownerId":"$owner","variantId":"$variant","templateId":"$templateId","state":"BORRADOR","version":$version,"frontPreviewId":null,"backPreviewId":null,"applications":$applications}"""
}
