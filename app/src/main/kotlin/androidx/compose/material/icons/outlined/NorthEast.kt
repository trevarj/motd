/*
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.compose.material.icons.outlined

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

public val Icons.Outlined.NorthEast: ImageVector
    get() {
        if (_northEast != null) {
            return _northEast!!
        }
        _northEast =
            materialIcon(name = "Outlined.NorthEast") {
                materialPath {
                    moveTo(9.0f, 5.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(6.59f)
                    lineTo(4.0f, 18.59f)
                    lineTo(5.41f, 20.0f)
                    lineTo(17.0f, 8.41f)
                    verticalLineTo(15.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineTo(5.0f)
                    horizontalLineTo(9.0f)
                    close()
                }
            }
        return _northEast!!
    }

private var _northEast: ImageVector? = null
