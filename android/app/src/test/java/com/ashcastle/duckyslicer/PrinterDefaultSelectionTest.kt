package com.ashcastle.duckyslicer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PrinterDefaultSelectionTest {
    @Test
    fun selectingBundledProcessFitsOnlyTheHeightsOutsideTheDeviceLimits() {
        val target = printer().copy(minLayerHeight = 0.12f, maxLayerHeight = 0.24f)
        val preset = quality("vendor", "Vendor fine", target).copy(
            layerHeightMm = 0.10f, firstLayerHeightMm = 0.30f,
        )
        val selected = SliceOptions().selectPrinter(target).selectQuality(preset)
        assertSame(preset, selected.quality)
        assertEquals(0.12f, selected.layerHeight, 0f)
        assertEquals(0.24f, selected.firstLayerHeight, 0f)
        val fine = preset.copy(layerHeightMm = 0.15f)
        val fineOptions = selected.selectQuality(fine)
        assertEquals(0.15f, fineOptions.layerHeight, 0f)
        assertEquals(0.24f, fineOptions.firstLayerHeight, 0f)
        assertEquals(0.30f, fine.firstLayerHeightMm, 0f)
    }

    @Test
    fun printerChangePreservesTypedValuesAndUserProfilesForExplicitReview() {
        val target = printer().copy(minLayerHeight = 0.12f, maxLayerHeight = 0.24f)
        val preset = quality("vendor", "Vendor fine", target).copy(
            layerHeightMm = 0.10f, firstLayerHeightMm = 0.30f,
        )
        val typed = SliceOptions().selectQuality(preset).copy(layerHeight = 0.11f).selectPrinter(target)
        assertEquals(0.11f, typed.layerHeight, 0f)
        assertEquals(0.24f, typed.firstLayerHeight, 0f)
        val user = typed.selectQuality(preset.copy(builtIn = false))
        assertEquals(0.10f, user.layerHeight, 0f)
        assertEquals(0.30f, user.firstLayerHeight, 0f)
        val invalid = target.copy(minLayerHeight = 0.3f, maxLayerHeight = 0.1f)
        assertEquals(0.10f, user.selectPrinter(invalid).selectQuality(preset).layerHeight, 0f)
    }

    @Test
    fun automaticWidthsAreNotReplacedOnConstructionOrProfileSelection() {
        val auto = QualityProfile.STANDARD.copy(
            outerWallLineWidth = 0f, innerWallLineWidth = 0f, topSurfaceLineWidth = 0f,
            sparseInfillLineWidth = 0f, internalSolidInfillLineWidth = 0f,
            supportLineWidth = 0f, initialLayerLineWidth = 0f,
        )
        listOf(SliceOptions(quality = auto), SliceOptions().selectQuality(auto)).forEach { options ->
            assertEquals(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f), listOf(
                options.outerWallLineWidth, options.innerWallLineWidth, options.topSurfaceLineWidth,
                options.sparseInfillLineWidth, options.internalSolidInfillLineWidth,
                options.supportLineWidth, options.initialLayerLineWidth,
            ))
        }
    }

    @Test
    fun snapmakerDefaultsDoNotRemainSelectedForAnotherPrinterWithSameNozzle() {
        val target = printer(defaultPrintProfile = "Vendor standard")
        val vendorQuality = quality("vendor-standard", "Vendor standard", target)
        val updated = SliceOptions().selectPrinter(
            target,
            ProfileCatalog(slicing = QualityProfile.builtIns + vendorQuality),
        )
        assertEquals(vendorQuality.id, updated.quality.id)
        QualityProfile.builtIns.forEach { preset ->
            assertEquals("Snapmaker", preset.brand)
            assertEquals(false, preset.compatiblePrinters.matchesPrinter(target))
            val matchingPrinter = PrinterProfile.builtIns.first {
                it.brand == "Snapmaker" && it.nozzleDiameter == preset.nozzleDiameter
            }
            assertEquals(true, preset.compatiblePrinters.matchesPrinter(matchingPrinter))
        }
    }

    @Test
    fun incompatibleSelectionsUseExactPrinterDefaultsAndPopulatePhysicalTools() {
        val printer = printer(
            extruderCount = 2,
            defaultPrintProfile = "Target quality",
            defaultFilamentProfiles = listOf("Target PLA", "Target support"),
        )
        val targetPla = filament("target-pla", "Target PLA", printer)
        val targetSupport = filament("target-support", "Target support", printer)
        val targetQuality = quality("target-quality", "Target quality", printer)
        val options = SliceOptions()
            .selectFilament(filament("foreign-filament", "Foreign filament", "Other printer"))
            .selectQuality(quality("foreign-quality", "Foreign quality", "Other printer"))

        val updated = options.selectPrinter(
            printer,
            ProfileCatalog(
                printers = listOf(printer),
                filaments = listOf(targetPla, targetSupport),
                slicing = listOf(targetQuality),
            ),
        )

        assertEquals(targetQuality.id, updated.quality.id)
        assertEquals(
            listOf(targetPla.id, targetSupport.id),
            updated.resolvedFilamentSlots().map(FilamentProfile::id),
        )
        assertEquals(targetPla.nozzleTemp, updated.nozzleTemp)
    }

    @Test
    fun compatibleCurrentSelectionsRemainSelected() {
        val printer = printer(
            defaultPrintProfile = "Vendor quality",
            defaultFilamentProfiles = listOf("Vendor filament"),
        )
        val currentFilament = filament("current-filament", "Current filament", printer)
        val currentQuality = quality("current-quality", "Current quality", printer)
        val options = SliceOptions()
            .selectFilament(currentFilament)
            .selectQuality(currentQuality)

        val updated = options.selectPrinter(
            printer,
            ProfileCatalog(
                printers = listOf(printer),
                filaments = listOf(
                    filament("vendor-filament", "Vendor filament", printer),
                    currentFilament,
                ),
                slicing = listOf(
                    quality("vendor-quality", "Vendor quality", printer),
                    currentQuality,
                ),
            ),
        )

        assertSame(currentFilament, updated.filamentProfile)
        assertSame(currentQuality, updated.quality)
    }

    @Test
    fun compatibleToolSlotsRemainWhileOnlyIncompatibleSlotsUseVendorDefaults() {
        val printer = printer(
            extruderCount = 2,
            defaultFilamentProfiles = listOf("Vendor primary", "Vendor support"),
        )
        val currentPrimary = filament("current-primary", "Current primary", printer)
        val incompatibleSecondary = filament("foreign-secondary", "Foreign secondary", "Other printer")
        val vendorPrimary = filament("vendor-primary", "Vendor primary", printer)
        val vendorSupport = filament("vendor-support", "Vendor support", printer)
        val options = SliceOptions()
            .selectFilament(currentPrimary)
            .copy(filamentSlots = listOf(currentPrimary, incompatibleSecondary))

        val updated = options.selectPrinter(
            printer,
            ProfileCatalog(
                printers = listOf(printer),
                filaments = listOf(vendorPrimary, vendorSupport, currentPrimary),
            ),
        )

        assertEquals(
            listOf(currentPrimary.id, vendorSupport.id),
            updated.resolvedFilamentSlots().map(FilamentProfile::id),
        )
    }

    @Test
    fun singleToolAlternativeDefaultsDoNotCreateVirtualFilamentSlots() {
        val printer = printer(
            extruderCount = 1,
            defaultFilamentProfiles = listOf("Preferred PLA", "Alternative PETG"),
        )
        val preferred = filament("preferred", "Preferred PLA", printer)
        val alternative = filament("alternative", "Alternative PETG", printer)
        val options = SliceOptions()
            .selectFilament(filament("foreign", "Foreign", "Other printer"))

        val updated = options.selectPrinter(
            printer,
            ProfileCatalog(
                printers = listOf(printer),
                filaments = listOf(preferred, alternative),
            ),
        )

        assertEquals(listOf(preferred.id), updated.resolvedFilamentSlots().map(FilamentProfile::id))
    }

    @Test
    fun semmDefaultAlternativesDoNotExpandToVirtualCapacity() {
        val printer = printer(
            extruderCount = MAX_FILAMENT_SLOTS,
            singleExtruderMultiMaterial = true,
            defaultFilamentProfiles = listOf("Preferred PLA", "Alternative PETG"),
        )
        val preferred = filament("preferred", "Preferred PLA", printer)
        val alternative = filament("alternative", "Alternative PETG", printer)
        val options = SliceOptions()
            .selectFilament(filament("foreign", "Foreign", "Other printer"))

        val updated = options.selectPrinter(
            printer,
            ProfileCatalog(
                printers = listOf(printer),
                filaments = listOf(preferred, alternative),
            ),
        )

        assertEquals(listOf(preferred.id), updated.resolvedFilamentSlots().map(FilamentProfile::id))
    }

    @Test
    fun selectingQualityReplacesOnlyFilamentsRestrictedToAnotherPrintProfile() {
        val printer = printer()
        val restricted = filament("restricted", "Restricted", printer).copy(
            compatiblePrints = listOf("Special quality"),
        )
        val general = filament("general", "General", printer)
        val normalQuality = quality("normal", "Normal quality", printer)
        val specialQuality = quality("special", "Special quality", printer)
        val catalog = ProfileCatalog(
            printers = listOf(printer),
            filaments = listOf(general, restricted),
            slicing = listOf(normalQuality, specialQuality),
        )

        val retained = SliceOptions()
            .selectPrinter(printer)
            .selectFilament(restricted)
            .selectQuality(specialQuality, catalog)
        val replaced = retained.selectQuality(normalQuality, catalog)

        assertEquals(restricted.id, retained.filamentProfile.id)
        assertEquals(general.id, replaced.filamentProfile.id)
        assertEquals(listOf(general.id), replaced.resolvedFilamentSlots().map(FilamentProfile::id))
    }

    private fun printer(
        extruderCount: Int = 1,
        singleExtruderMultiMaterial: Boolean = false,
        defaultPrintProfile: String = "",
        defaultFilamentProfiles: List<String> = emptyList(),
    ) = PrinterProfile.CUSTOM_CARTESIAN.copy(
        id = "target-printer",
        name = "Target printer",
        extruderCount = extruderCount,
        singleExtruderMultiMaterial = singleExtruderMultiMaterial,
        defaultPrintProfile = defaultPrintProfile,
        defaultFilamentProfiles = defaultFilamentProfiles,
    )

    private fun filament(id: String, name: String, printer: PrinterProfile) =
        filament(id, name, printer.name)

    private fun filament(id: String, name: String, printerName: String) =
        FilamentProfile.GENERIC_PLA.copy(
            id = id,
            name = name,
            compatiblePrinters = listOf(printerName),
        )

    private fun quality(id: String, name: String, printer: PrinterProfile) =
        quality(id, name, printer.name)

    private fun quality(id: String, name: String, printerName: String) =
        QualityProfile.STANDARD.copy(
            id = id,
            name = name,
            nozzleDiameter = 0.4f,
            compatiblePrinters = listOf(printerName),
        )
}
