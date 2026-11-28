package com.shify.app.ui.screens.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.FileRow
import com.shify.app.ui.components.FormatChoiceRow
import com.shify.app.ui.components.FormatChoiceState
import com.shify.app.ui.components.FormatPill
import com.shify.app.ui.components.FormatTile
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.NavPill
import com.shify.app.ui.components.OutlineFillWord
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.ProgressTrack
import com.shify.app.ui.components.QualitySlider
import com.shify.app.ui.components.QueueRow
import com.shify.app.ui.components.QueueRowState
import com.shify.app.ui.components.SegmentedControl
import com.shify.app.ui.components.SettingRow
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.ShifyToggle
import com.shify.app.ui.components.ShifyWordmark
import com.shify.app.ui.components.Stamp
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyType

@Composable
fun ComponentGalleryScreen(
    onBack: () -> Unit
) {
    val colors = ShifyTheme.colors

    var sliderVal by remember { mutableIntStateOf(82) }
    var toggleChecked by remember { mutableStateOf(true) }
    var segmentedIndex by remember { mutableIntStateOf(1) }
    var selectedNavTab by remember { mutableStateOf("STUDIO") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GhostPill(text = "← CLOSE GALLERY", onClick = onBack)
                    Text(text = "16 TOKENS", style = ShifyType.monoLabel, color = colors.muted)
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Component Gallery",
                    style = ShifyType.display(36f),
                    color = colors.text
                )
            }

            // 1. FormatPill
            item {
                GallerySection(title = "1. FormatPill") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormatPill(text = "JPG", backgroundColor = colors.formatImage)
                        FormatPill(text = "MP3", backgroundColor = colors.formatAudio)
                        FormatPill(text = "MP4", backgroundColor = colors.formatVideo)
                        FormatPill(text = "DONE ✓", backgroundColor = colors.lime)
                        FormatPill(text = "RETRY", backgroundColor = colors.error)
                    }
                }
            }

            // 2. GhostPill
            item {
                GallerySection(title = "2. GhostPill") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostPill(text = "← STUDIO", onClick = {})
                        GhostPill(text = "FILES", onClick = {})
                        GhostPill(text = "GALLERY", onClick = {})
                    }
                }
            }

            // 3. PrimaryButton
            item {
                GallerySection(title = "3. PrimaryButton (4 Variants)") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(text = "Enter the studio →", onClick = {}, variant = ButtonVariant.LIME)
                        PrimaryButton(text = "Save to Files", onClick = {}, variant = ButtonVariant.BONE)
                        PrimaryButton(text = "Cancel remaining", onClick = {}, variant = ButtonVariant.OUTLINED)
                        PrimaryButton(text = "✕", onClick = {}, variant = ButtonVariant.ICON_SQUARE)
                    }
                }
            }

            // 4. Card
            item {
                GallerySection(title = "4. Card") {
                    ShifyCard {
                        Text(text = "Card content on panel background with radius 22", style = ShifyType.body(15f), color = colors.text)
                    }
                }
            }

            // 5. FormatTile
            item {
                GallerySection(title = "5. FormatTile") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormatTile(format = "JPG", targets = "→ PNG WEBP", familyColor = colors.formatImage, modifier = Modifier.weight(1f))
                        FormatTile(format = "MP3", targets = "→ WAV FLAC", familyColor = colors.formatAudio, modifier = Modifier.weight(1f))
                        FormatTile(format = "MP4", targets = "→ MOV WEBM", familyColor = colors.formatVideo, modifier = Modifier.weight(1f))
                    }
                }
            }

            // 6. FormatChoiceRow
            item {
                GallerySection(title = "6. FormatChoiceRow (Disabled, Default, Selected)") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormatChoiceRow(
                            format = "JPG",
                            detailLine1 = "You're already here",
                            state = FormatChoiceState.DISABLED,
                            onClick = {}
                        )
                        FormatChoiceRow(
                            format = "PNG",
                            detailLine1 = "Lossless",
                            detailLine2 = "≈ 11.2 MB",
                            state = FormatChoiceState.DEFAULT,
                            onClick = {}
                        )
                        FormatChoiceRow(
                            format = "WEBP",
                            detailLine1 = "Smaller · picked",
                            detailLine2 = "≈ 1.1 MB",
                            state = FormatChoiceState.SELECTED,
                            onClick = {}
                        )
                    }
                }
            }

            // 7. FileRow (Log)
            item {
                GallerySection(title = "7. FileRow (Log: Normal & Failed)") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FileRow(
                            title = "sunset_goa_0412.jpg",
                            pairAndSizes = "JPG→WEBP · 3.8→1.1 MB",
                            timeOrAction = "14:02",
                            familyColor = colors.formatImage
                        )
                        FileRow(
                            title = "menu_scan.jpg",
                            pairAndSizes = "JPG→WEBP · Failed",
                            timeOrAction = "RETRY",
                            familyColor = colors.formatImage,
                            isFailed = true,
                            onRetryClick = {}
                        )
                    }
                }
            }

            // 8. QueueRow (Progress)
            item {
                GallerySection(title = "8. QueueRow (Done, Running, Failed)") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QueueRow(filename = "sunset_goa_0412.jpg", state = QueueRowState.Done)
                        QueueRow(filename = "street_food.png", state = QueueRowState.Running(64))
                        QueueRow(filename = "menu_scan.jpg", state = QueueRowState.Failed("corrupt header"), onRetryClick = {})
                    }
                }
            }

            // 9. ProgressTrack
            item {
                GallerySection(title = "9. ProgressTrack") {
                    ProgressTrack(progressPercent = 64, height = 10.dp)
                }
            }

            // 10. Slider (Quality)
            item {
                GallerySection(title = "10. QualitySlider") {
                    QualitySlider(value = sliderVal, onValueChange = { sliderVal = it })
                }
            }

            // 11. Toggle
            item {
                GallerySection(title = "11. ShifyToggle (Off & On)") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Interactive toggle", style = ShifyType.body(16f), color = colors.text)
                        ShifyToggle(checked = toggleChecked, onCheckedChange = { toggleChecked = it })
                    }
                }
            }

            // 12. SegmentedControl
            item {
                GallerySection(title = "12. SegmentedControl") {
                    SegmentedControl(
                        options = listOf("BATT", "BALANCED", "MAX"),
                        selectedIndex = segmentedIndex,
                        onOptionSelected = { segmentedIndex = it }
                    )
                }
            }

            // 13. NavPill
            item {
                GallerySection(title = "13. NavPill") {
                    NavPill(currentRoute = selectedNavTab, onNavigate = { selectedNavTab = it })
                }
            }

            // 14. SettingRow
            item {
                GallerySection(title = "14. SettingRow") {
                    Column {
                        SettingRow(label = "Output folder") {
                            Text(text = "Downloads/SHIFY", style = ShifyType.monoLabel, color = colors.muted)
                        }
                        SettingRow(label = "Haptics") {
                            ShifyToggle(checked = true, onCheckedChange = {})
                        }
                    }
                }
            }

            // 15. OutlineFillWord
            item {
                GallerySection(title = "15. OutlineFillWord (WEBP @ 64%)") {
                    OutlineFillWord(word = "WEBP", progressPercent = 64, fontSizeSp = 72f)
                }
            }

            // 16. Stamp
            item {
                GallerySection(title = "16. Stamp (+7° rotated)") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Stamp(text = "WEBP")
                    }
                }
            }

            // 17. ShifyWordmark
            item {
                GallerySection(title = "17. ShifyWordmark (Bricolage 800, -4° FY, 20dp dot)") {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(colors.ink)
                            .padding(horizontal = 32.dp, vertical = 22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ShifyWordmark()
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(60.dp))
            }
        }
    }
}

@Composable
private fun GallerySection(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = ShifyTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title.uppercase(), style = ShifyType.monoLabel, color = colors.lime)
        Spacer(modifier = Modifier.height(8.dp))
        content()
    }
}
