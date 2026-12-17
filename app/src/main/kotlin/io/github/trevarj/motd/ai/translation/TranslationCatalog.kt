package io.github.trevarj.motd.ai.translation

private const val ATTACHMENTS = "https://firefox-settings-attachments.cdn.mozilla.net/main-workspace/translations-models/"

internal data class TranslationAsset(
    val fileName: String,
    val attachment: String,
    val sizeBytes: Long,
    val sha256: String,
) {
    val url: String get() = ATTACHMENTS + attachment
}

internal class PinnedTranslationPack(
    direction: TranslationDirection,
    version: String,
    val assets: List<TranslationAsset>,
) {
    val pack = TranslationPack(direction, assets.sumOf { it.sizeBytes }, version)
    val directoryName: String get() = "${pack.direction.id}-${pack.version}"
}

internal val pinnedTranslationPacks =
    listOf(
        PinnedTranslationPack(
            TranslationDirection("ar", "en"),
            "2.2",
            listOf(
                TranslationAsset(
                    "lex.bin",
                    "856e509e-56c6-4b05-ab20-acd66650eaf0.bin",
                    4_627_200L,
                    "4b45f14dbea40d368093a13563fc1ca48457ee70c1291c82b206f3baff210081",
                ),
                TranslationAsset(
                    "model.bin",
                    "d66f948a-452f-45d4-adc1-e9cb9acb8766.bin",
                    31_561_787L,
                    "7b7af0282dc5f4d8805b9a298c2fa828967e3f09ca10f1942ebeea0b2cfc12fa",
                ),
                TranslationAsset(
                    "vocab.spm",
                    "2dc6ab68-1f3e-4149-9c7c-d3dc1e6f70c3.spm",
                    860_035L,
                    "51b4ee3f828d10015464523d0b4f5a6c086b0b2a9bde716a581001cf6c260366",
                ),
            ),
        ),
        PinnedTranslationPack(
            TranslationDirection("en", "ar"),
            "2.2",
            listOf(
                TranslationAsset(
                    "lex.bin",
                    "d821aec4-485b-4747-b643-6e63cda5117d.bin",
                    3_139_692L,
                    "2b7194817c5dd9225ca90c0d908cc92e1d6d1f45625781a5feb037ac568d6a61",
                ),
                TranslationAsset(
                    "model.bin",
                    "e282aa49-a77e-466e-b1b7-f98f34a9ea58.bin",
                    31_561_787L,
                    "ae659d7045fc2e5d6ba50583586a5d94ee4358d92c019847e37b57a0e627faa8",
                ),
                TranslationAsset(
                    "vocab.spm",
                    "793d9667-7929-4375-855d-96bbed2f113d.spm",
                    863_591L,
                    "8d93c54aa5e2044c416ec680b5ff9af0227bd698521666e8b1a1ea1b041fbae8",
                ),
            ),
        ),
        PinnedTranslationPack(
            TranslationDirection("en", "es"),
            "2.1",
            listOf(
                TranslationAsset(
                    "lex.bin",
                    "1834a61e-0331-4c4a-bbc0-dda02afa8188.bin",
                    4_198_436L,
                    "7d51237c0a07027dcd61643cfbbb0f8c48597d19907ef53d2cae9d6bec2cf25c",
                ),
                TranslationAsset(
                    "model.bin",
                    "a4ba0e94-16de-4058-9a44-5bbbbb3c8640.bin",
                    31_561_787L,
                    "3b1c399511c01c84c36fae5c0524df44096288efdc8236e182b5c97d7ad2244c",
                ),
                TranslationAsset(
                    "vocab.spm",
                    "170634fd-511a-4a28-b723-0a1025c67feb.spm",
                    816_054L,
                    "5ae254fa9b15aa182e70fd2a6186b1333c63a29a48043a9224c6aa4fcac058ad",
                ),
            ),
        ),
        PinnedTranslationPack(
            TranslationDirection("en", "ja"),
            "2.3",
            listOf(
                TranslationAsset(
                    "lex.bin",
                    "87258444-8fac-4d3c-a175-9275e9d10ffa.bin",
                    4_128_360L,
                    "edfb7eb47b98a2689b804ab3614c31b24f1257aa54b1154da3d85e1ae8152d9f",
                ),
                TranslationAsset(
                    "model.bin",
                    "4e19636e-4644-4072-8a05-9ef695d4a3ae.bin",
                    43_849_787L,
                    "59ae659f9bb63e4f81f474fe3c03d3f4499434b5f9e779fab7c12a45f31fd562",
                ),
                TranslationAsset(
                    "vocab.spm",
                    "cdea5422-fe0d-4941-a653-ca090423e8f8.spm",
                    796_275L,
                    "970c98d174fc01e0339fbabbf45af36a4be3f26f819ec1a5ea1189f71e091889",
                ),
                TranslationAsset(
                    "target-vocab.spm",
                    "5c1a663f-5736-4100-b681-c6737fe79cb5.spm",
                    827_144L,
                    "3b3d9f8f3a034d98d0a476f1794fa79c01e4e98a967ceb6777a66ba2d03ec1e1",
                ),
            ),
        ),
        PinnedTranslationPack(
            TranslationDirection("es", "en"),
            "2.0",
            listOf(
                TranslationAsset(
                    "lex.bin",
                    "a55a9cf2-8a8c-4942-a528-91e93d081746.bin",
                    4_636_248L,
                    "e2610211d3b9577d012638fe7e7e74ed7b4b708ce96b9e792e67c282a6492daa",
                ),
                TranslationAsset(
                    "model.bin",
                    "d7256ea9-7731-4f15-866c-62998eef93b9.bin",
                    31_561_787L,
                    "4aed7734152ae0045d1a69ae49c86cfda18f53c61f90e95e1d1de1c7c7c3b033",
                ),
                TranslationAsset(
                    "vocab.spm",
                    "8695cc3d-7897-4c29-808b-bc983a93d1cd.spm",
                    816_054L,
                    "5ae254fa9b15aa182e70fd2a6186b1333c63a29a48043a9224c6aa4fcac058ad",
                ),
            ),
        ),
        PinnedTranslationPack(
            TranslationDirection("ja", "en"),
            "2.1",
            listOf(
                TranslationAsset(
                    "lex.bin",
                    "4e6b3270-8a2f-491d-b717-f99749328622.bin",
                    9_348_172L,
                    "525f412f0d210536c2933c78ae395fa0bf2b5ee6cc5dda61ebc2e79410ebaee4",
                ),
                TranslationAsset(
                    "model.bin",
                    "2b066368-11b5-4cee-92e8-e6156b334f80.bin",
                    43_977_787L,
                    "3a603e20bfe1be86071913f9e23ab5129075bc0a8490151020ac4821e4f17302",
                ),
                TranslationAsset(
                    "vocab.spm",
                    "6f4898e3-ebaa-4a79-a1af-93a4f65b96fa.spm",
                    1_443_222L,
                    "5cb217758bae05877bb3f0c2f612e4e7c1e4cb03c10db11f4a47098d7ae62919",
                ),
            ),
        ),
    )
