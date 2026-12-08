/*
 *     Pupil, Hitomi.la viewer for Android
 *     Copyright (C) 2019  tom5079
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package xyz.quaver.pupil.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import xyz.quaver.pupil.R
import xyz.quaver.pupil.util.DefaultQuery

/** 屏蔽模式只展示标题和已屏蔽标签；输入、联想由外层共用的 TagInputField 提供。 */
@Composable
fun SearchFilterEditor(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.search_filters_back))
            }
            Text(stringResource(R.string.search_banned_tags_title), style = MaterialTheme.typography.titleMedium)
        }
        if (DefaultQuery.bannedTags.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DefaultQuery.bannedTags.forEach { tag ->
                TagChip(tag.toString(), enabled = false,
                    leftIcon = { area, part ->
                        if (area == "female" || area == "male") Spacer(Modifier.width(10.dp))
                        else TagChipIcon(area, part)
                    },
                    rightIcon = { _, _ ->
                        Icon(Icons.Default.Cancel,
                            contentDescription = stringResource(R.string.search_banned_tags_remove) + " " + tagLabel(tag.namespace.orEmpty(), tag.tag),
                            modifier = Modifier.padding(8.dp).size(16.dp).clickable { DefaultQuery.unban(tag) })
                    })
            }
        }
    }
}
