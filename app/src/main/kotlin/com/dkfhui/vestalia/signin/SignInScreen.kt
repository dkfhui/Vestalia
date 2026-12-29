package com.dkfhui.vestalia.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.VestaliaTheme

@Composable
fun SignInScreen(state: SessionState.SignedOut, onSignIn: (username: String, password: String) -> Unit) {
    var username by rememberSaveable { mutableStateOf("") }
    // Not saveable, because Android can write saved state to disk.
    var password by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(false) }
    val canSubmit = username.isNotBlank() && password.isNotEmpty() && !state.isSigningIn
    val submit = { if (canSubmit) onSignIn(username.trim(), password) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.sign_in_intro))
            state.problem?.let { ProblemMessage(it) }
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.sign_in_username)) },
                singleLine = true,
                enabled = !state.isSigningIn,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentType = ContentType.Username + ContentType.EmailAddress },
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.sign_in_password)) },
                singleLine = true,
                enabled = !state.isSigningIn,
                visualTransformation =
                    if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                        Text(
                            stringResource(
                                if (isPasswordVisible) {
                                    R.string.sign_in_hide_password
                                } else {
                                    R.string.sign_in_show_password
                                },
                            ),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
            )
            Button(onClick = submit, enabled = canSubmit, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.isSigningIn) R.string.sign_in_busy else R.string.sign_in_button))
            }
        }
    }
}

@Composable
private fun ProblemMessage(problem: SignInProblem) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(
                when (problem) {
                    SignInProblem.WRONG_PASSWORD -> R.string.sign_in_wrong_password
                    SignInProblem.SIGNED_OUT_BY_FIREBOARD -> R.string.sign_in_signed_out
                    SignInProblem.TOO_MANY_REQUESTS -> R.string.sign_in_too_many_requests
                    SignInProblem.OFFLINE -> R.string.sign_in_offline
                    SignInProblem.OTHER -> R.string.sign_in_other
                },
            ),
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Preview
@Composable
private fun SignInScreenPreview() {
    VestaliaTheme {
        SignInScreen(SessionState.SignedOut(problem = SignInProblem.WRONG_PASSWORD)) { _, _ -> }
    }
}
