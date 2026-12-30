package com.ljyh.mei.ui.screen.pet

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ljyh.mei.ai.PetAgent
import com.ljyh.mei.constants.AiPetApiKeyKey
import com.ljyh.mei.constants.AiPetBaseUrlKey
import com.ljyh.mei.constants.AiPetEnabledKey
import com.ljyh.mei.constants.AiPetImageKey
import com.ljyh.mei.constants.AiPetMcpUrlKey
import com.ljyh.mei.constants.AiPetModelKey
import com.ljyh.mei.constants.AiPetColumnsKey
import com.ljyh.mei.constants.AiPetRowsKey
import com.ljyh.mei.constants.ProgressBarStyle
import com.ljyh.mei.constants.ProgressBarStyleKey
import com.ljyh.mei.ui.local.LocalNavController
import com.ljyh.mei.ui.navigation.MeiloXPinnedListPage
import com.ljyh.mei.ui.screen.Screen
import com.ljyh.mei.ui.screen.setting.SettingsEntry
import com.ljyh.mei.ui.screen.setting.SettingsGroup
import com.ljyh.mei.utils.dataStore
import com.ljyh.mei.utils.rememberPreference
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Composable
fun AiPetSettingsScreen() {
    val nav = LocalNavController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (enabled, setEnabled) = rememberPreference(AiPetEnabledKey, false)
    val (baseUrl, setBaseUrl) = rememberPreference(AiPetBaseUrlKey, "https://api.deepseek.com/v1")
    val (apiKey, setApiKey) = rememberPreference(AiPetApiKeyKey, "")
    val (model, setModel) = rememberPreference(AiPetModelKey, "deepseek-chat")
    val (mcpUrl, setMcpUrl) = rememberPreference(AiPetMcpUrlKey, "")
    val (image, setImage) = rememberPreference(AiPetImageKey, "")
    val (columns, setColumns) = rememberPreference(AiPetColumnsKey, 4)
    val (rows, setRows) = rememberPreference(AiPetRowsKey, 3)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                petImageFile(context).outputStream().use { input.copyTo(it) }
            }
            withContext(Dispatchers.Main) { setImage("pet-image.png?v=" + System.currentTimeMillis()) }
        }
    }
    MeiloXPinnedListPage(title = "AI 宠物", onNavigateBack = nav::navigateUp) {
        item {
            SettingsGroup("交互宠物") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("启用交互宠物", Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = setEnabled)
                }
                SettingsEntry(
                    if (image.isBlank()) "导入宠物图片（精灵图）" else "更换宠物图片（精灵图）", "photo",
                ) { picker.launch("image/*") }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(columns.toString(), { it.toIntOrNull()?.let(setColumns) },
                        label = { Text("列数") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(rows.toString(), { it.toIntOrNull()?.let(setRows) },
                        label = { Text("行数") }, modifier = Modifier.weight(1f).padding(start = 8.dp))
                }
                Text("精灵图按列×行切帧循环播放，如 4×3=12 帧；单图填 1×1。",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                if (enabled) PetSprite(rememberPetConfig(), running = true, size = 72.dp,
                    modifier = Modifier.padding(16.dp))
                SettingsEntry("和 AI 宠物聊天", "bubble.left.and.bubble.right") {
                    Screen.AiPetChat.navigate(nav)
                }
            }
        }
        item {
            SettingsGroup("AI API（OpenAI 兼容）") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(baseUrl, setBaseUrl, label = { Text("Base URL") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(apiKey, setApiKey, label = { Text("API Key（仅存本地）") },
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(model, setModel, label = { Text("模型名") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(mcpUrl, setMcpUrl, label = { Text("MCP 服务器 URL（可选，HTTP）") },
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun AiPetChatScreen() {
    val nav = LocalNavController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val baseUrl by rememberPreference(AiPetBaseUrlKey, "https://api.deepseek.com/v1")
    val apiKey by rememberPreference(AiPetApiKeyKey, "")
    val model by rememberPreference(AiPetModelKey, "deepseek-chat")
    val mcpUrl by rememberPreference(AiPetMcpUrlKey, "")
    val messages = remember { mutableStateListOf<Pair<String, String>>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex) }

    fun agent() = PetAgent(baseUrl, apiKey, model, mcpUrl, mapOf(
        "set_pet_image" to { args ->
            val url = args.get("url").asString
            withContext(Dispatchers.IO) {
                OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) error("download HTTP ${resp.code}")
                    petImageFile(context).writeBytes(resp.body!!.bytes())
                }
                context.dataStore.edit {
                    it[AiPetImageKey] = "pet-image.png?v=" + System.currentTimeMillis()
                    args.get("columns")?.asInt?.let { c -> it[AiPetColumnsKey] = c }
                    args.get("rows")?.asInt?.let { r -> it[AiPetRowsKey] = r }
                    it[AiPetEnabledKey] = true
                }
            }
            "pet image updated"
        },
        "set_pet_enabled" to { args ->
            context.dataStore.edit { it[AiPetEnabledKey] = args.get("enabled").asBoolean }
            "done"
        },
        "set_progress_style" to { args ->
            val style = ProgressBarStyle.entries.firstOrNull {
                it.name.equals(args.get("style").asString, ignoreCase = true)
            } ?: error("unknown style")
            context.dataStore.edit { it[ProgressBarStyleKey] = style.name }
            "progress style = ${style.name}"
        },
    ))

    MeiloXPinnedListPage(title = "AI 宠物", onNavigateBack = nav::navigateUp) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    items(messages) { (role, text) ->
                        Text((if (role == "user") "我：" else "宠物：") + text,
                            Modifier.padding(vertical = 6.dp))
                    }
                    if (busy) item { Text("思考中…", Modifier.padding(vertical = 6.dp)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(input, { input = it }, label = { Text("说点什么，或让它换个宠物") },
                        modifier = Modifier.weight(1f))
                    Button(onClick = {
                        val text = input.trim()
                        if (text.isEmpty() || busy) return@Button
                        input = ""; messages.add("user" to text); busy = true
                        scope.launch {
                            val reply = runCatching { agent().chat(messages.toList()) }
                                .getOrElse { "出错了：${it.message}" }
                            messages.add("assistant" to reply); busy = false
                        }
                    }, enabled = !busy, modifier = Modifier.padding(start = 8.dp)) { Text("发送") }
                }
            }
        }
    }
}
