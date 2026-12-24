package com.garfiec.librechat.core.model.tchat

/** Why a sign-in step was refused, for the screen to word. */
enum class TchatSignInProblem {
    WrongCredentials,
    AccountDisabled,
    EmailTaken,
    PasswordRejected,
    CodeIncorrect,
    CodeExpired,

    /** The address already has a password account, so TensorGrid asks for that password instead. */
    GooglePasswordRequired,
    RateLimited,
    NoConnection,
    Failed,
}
