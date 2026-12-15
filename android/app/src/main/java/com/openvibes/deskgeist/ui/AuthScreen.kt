package com.openvibes.deskgeist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.R
import com.openvibes.deskgeist.cleanAddress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The first screen: the mark, the address of your server, then sign in (or create the one account). */
@Composable
fun AuthScreen(app: AppModel) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(app.store.server) }
    var email by remember { mutableStateOf(app.store.email) }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var probe by remember { mutableStateOf<AppModel.Probe?>(null) }
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(address) {
        probe = null
        problem = null
        if (cleanAddress(address) == null) return@LaunchedEffect
        delay(700)
        checking = true
        try { probe = app.probe(address) } catch (e: ApiException) { problem = e.message }
        checking = false
    }

    val fresh = probe?.hasOwner == false
    fun go() {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                val p = probe ?: app.probe(address)
                app.signIn(p.base, email.trim(), password, if (!p.hasOwner) name.trim() else null)
                password = ""
            } catch (e: ApiException) {
                problem = e.message
            }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().background(C.ink).statusBarsPadding().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Image(painterResource(R.drawable.ic_mark), null, Modifier.size(104.dp))
            Text("Deskgeist", style = T.h1)
            Text("The mind under your desk.", style = T.body, color = C.mut, modifier = Modifier.padding(bottom = 10.dp))
            Field(
                address, { address = it }, label = "Server address", placeholder = "http://100.64.0.1:8920", keyboard = KeyboardType.Uri, mono = true,
                help = when {
                    checking -> "Looking for your server…"
                    probe != null -> "Found Deskgeist ${probe?.version}."
                    else -> "The address of the PC where Deskgeist runs. It is never stored anywhere but on this phone."
                },
            )
            if (fresh) Field(name, { name = it }, label = "Your name")
            Field(email, { email = it }, label = "Email", keyboard = KeyboardType.Email, ime = ImeAction.Next)
            Field(
                password, { password = it }, label = "Password", password = true, ime = ImeAction.Go, onGo = ::go,
                help = if (fresh) "At least 10 characters. There is one account, yours; nobody can sign up after you." else null,
            )
            problem?.let { Text(it, style = T.small, color = C.red, modifier = Modifier.fillMaxWidth()) }
            DgButton(if (fresh) "Create account" else "Sign in", ::go, Modifier.fillMaxWidth(), Kind.Primary, busy = busy, enabled = address.isNotBlank() && email.isNotBlank() && password.isNotEmpty())
        }
    }
}
