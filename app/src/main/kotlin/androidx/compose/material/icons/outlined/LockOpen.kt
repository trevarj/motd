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

public val Icons.Outlined.LockOpen: ImageVector
    get() {
        if (_lockOpen != null) return _lockOpen!!
        _lockOpen =
            materialIcon(name = "Outlined.LockOpen") {
                materialPath {
                    moveTo(18f, 8f)
                    horizontalLineTo(17f)
                    verticalLineTo(6f)
                    curveTo(17f, 3.24f, 14.76f, 1f, 12f, 1f)
                    reflectiveCurveTo(7f, 3.24f, 7f, 6f)
                    horizontalLineTo(9f)
                    curveTo(9f, 4.34f, 10.34f, 3f, 12f, 3f)
                    reflectiveCurveTo(15f, 4.34f, 15f, 6f)
                    verticalLineTo(8f)
                    horizontalLineTo(6f)
                    curveTo(4.9f, 8f, 4f, 8.9f, 4f, 10f)
                    verticalLineTo(20f)
                    curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f)
                    horizontalLineTo(18f)
                    curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
                    verticalLineTo(10f)
                    curveTo(20f, 8.9f, 19.1f, 8f, 18f, 8f)
                    close()
                    moveTo(18f, 20f)
                    horizontalLineTo(6f)
                    verticalLineTo(10f)
                    horizontalLineTo(18f)
                    close()
                    moveTo(12f, 17f)
                    curveTo(13.1f, 17f, 14f, 16.1f, 14f, 15f)
                    reflectiveCurveTo(13.1f, 13f, 12f, 13f)
                    reflectiveCurveTo(10f, 13.9f, 10f, 15f)
                    reflectiveCurveTo(10.9f, 17f, 12f, 17f)
                    close()
                }
            }
        return _lockOpen!!
    }

private var _lockOpen: ImageVector? = null
