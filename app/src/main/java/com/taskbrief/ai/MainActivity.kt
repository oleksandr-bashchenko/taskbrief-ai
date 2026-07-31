package com.taskbrief.ai

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TaskBriefApp()
        }
    }
}

enum class OutputType(val label: String) {
    Brief("Короткий brief"),
    TechSpec("ТЗ для розробника"),
    Backlog("Список задач"),
    UserStories("User stories"),
    AcceptanceCriteria("Acceptance criteria"),
    Questions("Уточнюючі питання"),
    Consultation("Консультація")
}

data class DraftTask(
    val title: String,
    val input: String,
    val outputType: OutputType,
    val result: String
)

@Composable
fun TaskBriefApp() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            val history = remember { mutableStateListOf<DraftTask>() }
            var screen by remember { mutableStateOf("create") }
            var selectedTask by remember { mutableStateOf<DraftTask?>(null) }

            when (screen) {
                "history" -> HistoryScreen(
                    history = history,
                    onOpen = {
                        selectedTask = it
                        screen = "result"
                    },
                    onCreate = {
                        selectedTask = null
                        screen = "create"
                    }
                )

                "result" -> ResultScreen(
                    task = selectedTask,
                    onBack = { screen = "create" },
                    onHistory = { screen = "history" }
                )

                else -> CreateTaskScreen(
                    onGenerated = {
                        history.add(0, it)
                        selectedTask = it
                        screen = "result"
                    },
                    onHistory = { screen = "history" }
                )
            }
        }
    }
}

@Composable
fun CreateTaskScreen(
    onGenerated: (DraftTask) -> Unit,
    onHistory: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(OutputType.TechSpec) }
    var isGenerating by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        status = if (granted) {
            "Дозвіл на мікрофон надано. Натисни голос ще раз для диктування."
        } else {
            "Без дозволу на мікрофон голосовий ввід не працюватиме."
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val matches = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            .orEmpty()
        if (matches.isNotEmpty()) {
            input = listOf(input, matches.first())
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
        }
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("TaskBrief AI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = onHistory) { Text("Історія") }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Опиши задачу текстом, голосом або додай фото. MVP вже готує структуру майбутнього AI-flow.",
                style = MaterialTheme.typography.bodyMedium
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Назва задачі") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Сирий опис задачі") },
                minLines = 7,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Дозвіл на голос")
                }

                Button(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uk-UA")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Опиши задачу")
                        }
                        speechLauncher.launch(intent)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Голос")
                }
            }

            OutlinedButton(
                onClick = {
                    status = "Фото/OCR буде додано наступним кроком: CameraX + ML Kit."
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Додати фото")
            }

            OutputTypeSelector(
                selectedType = selectedType,
                onSelect = { selectedType = it }
            )

            Button(
                onClick = {
                    isGenerating = true
                    status = "Формую структурований текст..."
                    scope.launch {
                        val generated = AiBriefGenerator.generate(
                            title = title.ifBlank { "Нова задача" },
                            input = input,
                            outputType = selectedType
                        )
                        isGenerating = false
                        status = ""
                        onGenerated(
                            DraftTask(
                                title = title.ifBlank { "Нова задача" },
                                input = input,
                                outputType = selectedType,
                                result = generated
                            )
                        )
                    }
                },
                enabled = input.isNotBlank() && !isGenerating,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isGenerating) "Генерація..." else "Сформувати")
            }

            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun OutputTypeSelector(
    selectedType: OutputType,
    onSelect: (OutputType) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Формат результату", fontWeight = FontWeight.SemiBold)
        OutputType.values().forEach { type ->
            val selected = selectedType == type
            if (selected) {
                Button(
                    onClick = { onSelect(type) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(type.label)
                }
            } else {
                OutlinedButton(
                    onClick = { onSelect(type) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(type.label)
                }
            }
        }
    }
}

@Composable
fun ResultScreen(
    task: DraftTask?,
    onBack: () -> Unit,
    onHistory: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val result = task?.result.orEmpty()

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(task?.title ?: "Результат", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onHistory) { Text("Історія") }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(task?.outputType?.label ?: "", fontWeight = FontWeight.SemiBold)

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(
                    text = result.ifBlank { "Результат ще не сформовано." },
                    modifier = Modifier.padding(16.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { clipboard.setText(AnnotatedString(result)) },
                    enabled = result.isNotBlank()
                ) {
                    Text("Копіювати")
                }
                OutlinedButton(
                    onClick = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, result)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Поділитися"))
                    },
                    enabled = result.isNotBlank()
                ) {
                    Text("Поділитися")
                }
            }

            OutlinedButton(onClick = onBack) { Text("Нова задача") }
        }
    }
}

@Composable
fun HistoryScreen(
    history: List<DraftTask>,
    onOpen: (DraftTask) -> Unit,
    onCreate: () -> Unit
) {
    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Історія", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onCreate) { Text("Нова") }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (history.isEmpty()) {
                Text("Поки немає збережених задач.")
            } else {
                history.forEach { task ->
                    Card(modifier = Modifier.clickable { onOpen(task) }) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(task.title, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(task.outputType.label, style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(task.input.take(120), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

object LocalBriefGenerator {
    fun generate(title: String, input: String, outputType: OutputType): String {
        return when (outputType) {
            OutputType.Brief -> brief(title, input)
            OutputType.TechSpec -> techSpec(title, input)
            OutputType.Backlog -> backlog(title, input)
            OutputType.UserStories -> userStories(title, input)
            OutputType.AcceptanceCriteria -> acceptanceCriteria(title, input)
            OutputType.Questions -> questions(title, input)
            OutputType.Consultation -> consultation(title, input)
        }
    }

    private fun brief(title: String, input: String) = """
        Назва: $title

        Короткий опис:
        $input

        Проблема:
        Потрібно уточнити, яку конкретну проблему користувача або бізнесу вирішує ця задача.

        Бажаний результат:
        Сформувати зрозумілий результат, який можна передати розробнику.

        Що уточнити:
        - Хто користувач?
        - Який головний сценарій?
        - Які дані треба зберігати?
        - Який результат вважається успіхом?
    """.trimIndent()

    private fun techSpec(title: String, input: String) = """
        # $title

        ## Контекст
        $input

        ## Бізнес-мета
        Описати, яку користь має дати реалізація задачі.

        ## Функціональні вимоги
        - Додати основний сценарій користувача.
        - Описати вхідні дані.
        - Описати очікуваний результат.

        ## Нефункціональні вимоги
        - Дані мають оброблятися без втрати.
        - Помилки мають бути зрозумілі користувачу.

        ## Acceptance criteria
        - Користувач може виконати основний сценарій.
        - Результат відповідає описаному очікуванню.
        - Помилки обробляються без аварійного завершення.

        ## Відкриті питання
        - Які ролі користувачів потрібні?
        - Чи потрібні інтеграції?
        - Чи потрібне збереження історії?
    """.trimIndent()

    private fun backlog(title: String, input: String) = """
        Backlog для: $title

        Вхідний опис:
        $input

        1. Уточнити бізнес-мету.
        2. Описати основний сценарій.
        3. Спроєктувати структуру даних.
        4. Реалізувати основну функцію.
        5. Додати обробку помилок.
        6. Протестувати сценарій.
    """.trimIndent()

    private fun userStories(title: String, input: String) = """
        User stories для: $title

        Контекст:
        $input

        - Як користувач, я хочу виконати основну дію, щоб отримати потрібний результат.
        - Як користувач, я хочу бачити помилки, щоб розуміти, що виправити.
        - Як власник продукту, я хочу мати критерії готовності, щоб прийняти роботу.
    """.trimIndent()

    private fun acceptanceCriteria(title: String, input: String) = """
        Acceptance criteria для: $title

        Контекст:
        $input

        - Given користувач має потрібні вхідні дані
        - When він запускає основну дію
        - Then система повертає очікуваний результат

        Помилки:
        - Якщо даних недостатньо, система показує зрозуміле повідомлення.
        - Якщо операція не вдалася, користувач не втрачає введений текст.
    """.trimIndent()

    private fun questions(title: String, input: String) = """
        Уточнюючі питання для: $title

        Опис:
        $input

        - Хто буде користувачем?
        - Яку проблему вирішує задача?
        - Який головний сценарій?
        - Які дані є на вході?
        - Що має бути на виході?
        - Чи потрібні ролі та права доступу?
        - Чи є інтеграції?
        - Які обмеження за часом або бюджетом?
    """.trimIndent()

    private fun consultation(title: String, input: String) = """
        Консультація по задачі: $title

        Що вже зрозуміло:
        $input

        Що виглядає ризиковано:
        - Може бракувати деталей для точної оцінки.
        - Потрібно уточнити MVP.

        Як спростити старт:
        - Вибрати один основний сценарій.
        - Не додавати інтеграції на першому етапі.
        - Спочатку зробити локальний прототип.

        Наступний крок:
        Відповісти на уточнюючі питання і сформувати коротке ТЗ.
    """.trimIndent()
}

object AiBriefGenerator {
    private val client = OkHttpClient()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun generate(title: String, input: String, outputType: OutputType): String {
        val baseUrl = BuildConfig.TASKBRIEF_API_BASE_URL.trimEnd('/')

        if (baseUrl.contains("example.workers.dev")) {
            return LocalBriefGenerator.generate(title, input, outputType) + "\n\n---\nAI API ще не налаштовано. Замініть TASKBRIEF_API_BASE_URL на URL вашого Cloudflare Worker."
        }

        return try {
            requestAi(baseUrl, title, input, outputType)
        } catch (error: Exception) {
            LocalBriefGenerator.generate(title, input, outputType) +
                "\n\n---\nAI-запит не виконався: ${error.message ?: "невідома помилка"}"
        }
    }

    private suspend fun requestAi(
        baseUrl: String,
        title: String,
        input: String,
        outputType: OutputType
    ): String = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("title", title)
            .put("input", input)
            .put("outputType", outputType.name)
            .toString()

        val request = Request.Builder()
            .url(baseUrl)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: $body")
            }

            val result = JSONObject(body).optString("result")
            if (result.isBlank()) {
                throw IOException("Порожня відповідь AI")
            }

            result
        }
    }
}
