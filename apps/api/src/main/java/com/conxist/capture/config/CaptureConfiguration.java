package com.conxist.capture.config;

import java.time.Clock;
import java.net.http.HttpClient;
import com.conxist.capture.adapter.extraction.TikaTextExtractor;
import com.conxist.capture.adapter.files.LocalFileStore;
import com.conxist.capture.adapter.files.RoutingFileStore;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.connectors.WorkspaceStorage;
import com.conxist.capture.application.CaptureContext;
import com.conxist.capture.application.CaptureUpload;
import com.conxist.capture.application.CapturedDocumentRepository;
import com.conxist.capture.application.LabelStoredFiles;
import com.conxist.capture.application.ReadFolders;
import com.conxist.capture.application.ReadingFolderRepository;
import com.conxist.capture.application.FileStore;
import com.conxist.capture.application.DeleteDocument;
import com.conxist.capture.application.EditMeeting;
import com.conxist.capture.application.ListDocuments;
import com.conxist.capture.application.ListSyncHistory;
import com.conxist.capture.application.ReadDocument;
import com.conxist.capture.application.ReadMeetingLibrary;
import com.conxist.capture.MeetingLibrary;
import com.conxist.capture.application.SyncHistory;
import com.conxist.capture.adapter.plaud.JdbcRecorderKeys;
import com.conxist.capture.adapter.plaud.PlaudTeamClient;
import com.conxist.platform.WorkspaceAccess;
import com.conxist.platform.SecretBox;
import com.conxist.capture.application.ConnectPlaudTeam;
import com.conxist.capture.application.ListRecorderConnections;
import com.conxist.capture.application.PlaudTeam;
import com.conxist.capture.application.SignInToPlaud;
import com.conxist.capture.application.ListPlaudRecordings;
import com.conxist.capture.application.RecordingPicks;
import com.conxist.capture.application.PlaudAccountConnections;
import com.conxist.capture.application.PlaudAccounts;
import com.conxist.capture.adapter.plaudaccount.PlaudMcpAccounts;
import com.conxist.capture.application.PlaudTeamConnections;
import com.conxist.capture.application.SyncRecorder;
import com.conxist.capture.application.TextExtractor;
import com.conxist.capture.domain.UploadPolicy;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.EventPublisher;
import com.conxist.platform.UnitOfWork;
import com.conxist.sources.NewSources;
import com.conxist.sources.SourceCatalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

/** Wires the capture use cases to their adapters. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class CaptureConfiguration {

    @Bean
    TextExtractor textExtractor(CaptureProperties properties) {
        return new TikaTextExtractor(properties.maxTextCharacters());
    }

    @Bean
    FileStore fileStore(CaptureProperties properties, SecretBox box, WorkspaceStorage storage) {
        return new RoutingFileStore(new LocalFileStore(properties.storageRoot(), box), storage);
    }

    @Bean
    CaptureContext captureContext(CurrentWorkspace workspace, EventPublisher events, UnitOfWork unitOfWork,
            Clock clock) {
        return new CaptureContext(workspace, events, unitOfWork, clock);
    }

    @Bean
    CaptureUpload captureUpload(SourceCatalog catalog, CaptureProperties properties, TextExtractor extractor,
            FileStore files, CapturedDocumentRepository documents, ReadingFolderRepository folders,
            CaptureContext context) {
        return new CaptureUpload(catalog, uploadPolicy(properties), extractor, files, documents, folders, context);
    }

    /** "Agents can read" for a folder of the workspace's storage (ADR 0038). */
    @Bean
    ReadFolders readFolders(ReadingFolderRepository folders, CapturedDocumentRepository documents,
            WorkspaceStorage storage, SourceCatalog catalog, NewSources newSources, CaptureProperties properties,
            TextExtractor extractor, CaptureContext context) {
        return new ReadFolders(folders, documents, storage, catalog, newSources, uploadPolicy(properties), extractor,
                context);
    }

    private static UploadPolicy uploadPolicy(CaptureProperties properties) {
        return new UploadPolicy(properties.maxFileBytes(), properties.acceptedMediaTypes());
    }

    @Bean
    JdbcRecorderKeys recorderKeys(JdbcClient jdbc, SecretBox box, Clock clock) {
        return new JdbcRecorderKeys(jdbc, box, clock);
    }

    @Bean
    PlaudTeam plaudTeam(PlaudProperties plaud, JdbcRecorderKeys keys, Clock clock) {
        return new PlaudTeamClient(plaudHttp(plaud), plaud.apiBaseUrl(), plaud.tokenUrl(), plaud.tokenAudience(),
                plaud.pageSize(), keys, clock);
    }

    @Bean
    PlaudAccounts plaudAccounts(PlaudProperties plaud, CaptureProperties capture, JdbcClient jdbc, SecretBox box,
            PlaudAccess connections, Clock clock) {
        return PlaudMcpAccounts.create(plaudHttp(plaud), plaud.account().mcpUrl(), plaud.account().redirectUri(),
                clock, jdbc, box, connections, capture.maxTextCharacters());
    }

    @Bean
    ListPlaudRecordings listPlaudRecordings(PlaudAccounts plaud, CapturedDocumentRepository documents,
            CaptureContext context) {
        return new ListPlaudRecordings(plaud, documents, context);
    }

    @Bean
    SignInToPlaud signInToPlaud(SourceCatalog catalog, PlaudAccounts plaud, PlaudAccountConnections accounts,
            PlaudTeamConnections teams, ListPlaudRecordings recordings, RecordingPicks picks, CaptureContext context,
            WorkspaceAccess access) {
        return new SignInToPlaud(catalog, plaud, accounts, teams, recordings, picks, context, access);
    }

    /** Plaud's APIs: timeouts, and no redirects, so a token is never sent to another host. */
    private static RestClient plaudHttp(PlaudProperties plaud) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(plaud.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
        requests.setReadTimeout(plaud.readTimeout());
        return RestClient.builder().requestFactory(requests).build();
    }

    @Bean
    ConnectPlaudTeam connectPlaudTeam(SourceCatalog catalog, JdbcRecorderKeys keys, PlaudTeam plaud,
            PlaudTeamConnections connections, PlaudAccountConnections accounts, CaptureContext context) {
        return new ConnectPlaudTeam(catalog, keys, plaud, connections, accounts, context);
    }

    @Bean
    SyncRecorder syncRecorder(SourceCatalog catalog, PlaudTeam plaud, PlaudTeamConnections connections,
            PlaudAccounts plaudAccounts, PlaudAccountConnections accounts, RecordingPicks picks,
            CapturedDocumentRepository documents, SyncHistory history, CaptureContext context,
            CaptureProperties capture) {
        return new SyncRecorder(catalog, plaud, connections, plaudAccounts, accounts, picks, documents, history,
                context, capture.maxTextCharacters());
    }

    @Bean
    ListSyncHistory listSyncHistory(SourceCatalog catalog, SyncHistory history, CurrentWorkspace workspace) {
        return new ListSyncHistory(catalog, history, workspace);
    }

    @Bean
    DeleteDocument deleteDocument(SourceCatalog catalog, CapturedDocumentRepository documents, FileStore files,
            CaptureContext context) {
        return new DeleteDocument(catalog, documents, files, context);
    }

    @Bean
    EditMeeting editMeeting(SourceCatalog catalog, CapturedDocumentRepository documents, CaptureContext context,
            CaptureProperties capture) {
        return new EditMeeting(catalog, documents, context, capture.maxTextCharacters());
    }

    @Bean
    ReadDocument readDocument(SourceCatalog catalog, CapturedDocumentRepository documents,
            CurrentWorkspace workspace) {
        return new ReadDocument(catalog, documents, workspace);
    }

    @Bean
    ListRecorderConnections listRecorderConnections(PlaudTeamConnections connections,
            PlaudAccountConnections accounts, CurrentWorkspace workspace) {
        return new ListRecorderConnections(connections, accounts, workspace);
    }

    @Bean
    ListDocuments listDocuments(CapturedDocumentRepository documents, CurrentWorkspace workspace) {
        return new ListDocuments(documents, workspace);
    }

    /** Names a source's folder and an upload's file in the workspace's storage, for the storage explorer (ADR 0036). */
    @Bean
    StoredFileLabels storedFileLabels(SourceCatalog catalog, CapturedDocumentRepository documents,
            ReadingFolderRepository folders) {
        return new LabelStoredFiles(catalog, documents, folders);
    }

    @Bean
    MeetingLibrary meetingLibrary(SourceCatalog catalog, CapturedDocumentRepository documents,
            CurrentWorkspace workspace) {
        return new ReadMeetingLibrary(catalog, documents, workspace);
    }
}
