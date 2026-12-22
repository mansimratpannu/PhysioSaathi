package com.physiosaathi.sync

// This file used to hold SyncApi, the HTTP client for the self-hosted backup
// server. Backup and family/doctor sharing moved to Firebase Auth + Firestore
// (see FirebaseServer.kt and FIREBASE_SETUP.md), so the client is gone and
// ApiResult now lives in ServerCredential.kt. The empty file remains only
// because the push route used for the migration cannot delete files; delete
// this file when convenient.
