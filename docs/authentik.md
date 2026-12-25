# Kopyo for Android behind authentik

When the reverse proxy in front of Kopyo asks authentik first, the app signs in to authentik in the browser and sends its token along. Kopyo's own sign-in comes after that.

1. Create a **public** OAuth2/OpenID provider with client ID `kopyo-android`:
   - grant types *authorization code* and *refresh token* (set them explicitly: providers made through the API start with none and fail with "The request is otherwise malformed")
   - redirect URI, type regex: `^io\.github\.revocx35\.kopyo(\.debug)?:/?/authentik$`
   - scopes openid, profile, email, offline_access, and an RS256 signing key
2. Give it an application, with the same people as Kopyo's own application.
3. The proxy provider of Kopyo and this provider list each other under *Federated OIDC Providers*, and the proxy provider has *intercept header auth* on.

The app finds authentik through the redirect of Kopyo's address. Tokens are encrypted with a key in the Android Keystore and are sent to Kopyo's address only.
