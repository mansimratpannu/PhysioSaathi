package com.physiosaathi.domain

/**
 * Names of medicines often written on the sheet after a fracture, an injury or an operation,
 * so a patient can pick one instead of typing it (and spelling it) on a small keyboard.
 *
 * NAMES ONLY. There are no doses, strengths or advice here, and nothing is suggested unless the
 * patient starts typing: the app never prescribes. What to take and how much always comes from
 * the doctor's sheet, and the name field still takes any text, so a medicine missing from this
 * list is typed as before.
 *
 * Generic names first, with a few well-known Indian brand names as "Brand (generic)", because
 * the strip in the patient's hand usually says the brand.
 */
object MedicineNames {

    /** A generic name and the brand names people know it by. */
    private data class Entry(val generic: String, val brands: List<String> = emptyList())

    private val ENTRIES = listOf(
        // Pain relief and fever
        Entry("Paracetamol", listOf("Crocin", "Calpol", "Dolo 650")),
        Entry("Ibuprofen", listOf("Brufen")),
        Entry("Ibuprofen + Paracetamol", listOf("Combiflam")),
        Entry("Diclofenac", listOf("Voveran")),
        Entry("Aceclofenac", listOf("Zerodol", "Hifenac")),
        Entry("Aceclofenac + Paracetamol", listOf("Zerodol-P")),
        Entry("Etoricoxib", listOf("Nucoxia")),
        Entry("Naproxen", listOf("Naprosyn")),
        Entry("Tramadol"),
        Entry("Tramadol + Paracetamol", listOf("Ultracet")),
        Entry("Serratiopeptidase"),
        Entry("Diclofenac gel", listOf("Volini")),

        // Nerve pain
        Entry("Pregabalin"),
        Entry("Gabapentin"),
        Entry("Methylcobalamin (Vitamin B12)"),

        // Muscle relaxants
        Entry("Thiocolchicoside", listOf("Myoril")),
        Entry("Tizanidine"),
        Entry("Chlorzoxazone"),
        Entry("Eperisone"),
        Entry("Methocarbamol"),
        Entry("Baclofen"),

        // Bones: calcium and vitamin D
        Entry("Calcium + Vitamin D3", listOf("Shelcal", "Calcimax")),
        Entry("Calcium citrate malate"),
        Entry("Cholecalciferol (Vitamin D3)", listOf("Uprise-D3", "Calcirol")),
        Entry("Alendronate"),
        Entry("Glucosamine"),

        // Stomach protection
        Entry("Pantoprazole", listOf("Pan", "Pantocid")),
        Entry("Omeprazole", listOf("Omez")),
        Entry("Rabeprazole", listOf("Razo", "Rablet")),
        Entry("Esomeprazole"),
        Entry("Antacid gel", listOf("Digene", "Gelusil")),
        Entry("Domperidone", listOf("Domstal")),

        // After an operation
        Entry("Amoxicillin + Clavulanic acid", listOf("Augmentin")),
        Entry("Cefuroxime"),
        Entry("Cefixime"),
        Entry("Aspirin"),
        Entry("Rivaroxaban"),
        Entry("Enoxaparin (injection)"),

        // Vitamins
        Entry("Vitamin C"),
        Entry("Multivitamin", listOf("Becosules", "Supradyn")),
        Entry("Iron + Folic acid"),
    )

    /** Every name the patient can pick, generic names first, then "Brand (generic)". */
    val ALL: List<String> = ENTRIES.map { it.generic } +
        ENTRIES.flatMap { e -> e.brands.map { "$it (${e.generic})" } }

    /**
     * Names matching what the patient has typed, best first, at most [limit].
     *
     * Case does not matter, and every typed word must appear ("calcium d3" finds the calcium and
     * vitamin D3 tablet). Names with a word starting with the text come before names that only
     * contain it somewhere. Blank text, or text that already is a whole name, gives nothing:
     * there is nothing left to suggest, and a list that stays open over a finished field is in
     * the way.
     */
    fun search(text: String, limit: Int = 6): List<String> {
        val query = text.trim().lowercase()
        if (query.isEmpty()) return emptyList()
        if (ALL.any { it.lowercase() == query }) return emptyList()
        val words = query.split(' ').filter { it.isNotEmpty() }
        val matches = ALL.filter { name -> words.all { name.lowercase().contains(it) } }
        val (starting, containing) = matches.partition { it.lowercase().startsWith(query) || wordStarts(it, query) }
        return (starting + containing).take(limit)
    }

    /** True if any word of [name] starts with [query] ("d3" finds "Calcium + Vitamin D3"). */
    private fun wordStarts(name: String, query: String): Boolean =
        name.lowercase().split(' ', '(', ')', '+', '-').any { it.startsWith(query) }
}
