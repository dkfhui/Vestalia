package com.dkfhui.vestalia

import android.app.Application
import com.dkfhui.vestalia.fireboard.FireboardClient
import com.dkfhui.vestalia.signin.EncryptedTokenStore
import com.dkfhui.vestalia.signin.Session

class VestaliaApplication : Application() {
    /** Lives as long as the app, because Fireboard's call limit applies across screens. */
    val session by lazy { Session(FireboardClient(), EncryptedTokenStore(this)) }
}
