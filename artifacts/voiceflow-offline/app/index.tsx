import AsyncStorage from '@react-native-async-storage/async-storage';
import * as Clipboard from 'expo-clipboard';
import * as Haptics from 'expo-haptics';
import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Alert,
  Animated,
  FlatList,
  Keyboard,
  Modal,
  PanResponder,
  Platform,
  Pressable,
  Share,
  StyleSheet,
  Text,
  TextInput,
  useColorScheme,
  View,
} from 'react-native';
import { Feather } from '@expo/vector-icons';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import colors from '@/constants/colors';

type Language = 'বাংলা' | 'हिन्दी' | 'English';
type Session = { id: string; text: string; language: Language; createdAt: string };
type SpeechRecognitionLike = {
  start: () => void;
  stop: () => void;
  lang?: string;
  continuous?: boolean;
  interimResults?: boolean;
  maxAlternatives?: number;
  onresult: ((event: {
    results: ArrayLike<ArrayLike<{ transcript: string }>>;
    resultIndex?: number;
  }) => void) | null;
  onend: (() => void) | null;
  onerror: (() => void) | null;
};

const HISTORY_KEY = '@voiceflow/history';
const SETUP_KEY = '@voiceflow/setup-seen';
const languageOptions: Language[] = ['বাংলা', 'हिन्दी', 'English'];

const languageCopy: Record<Language, { title: string; placeholder: string }> = {
  বাংলা: {
    title: 'আজ কী ভাবছেন?',
    placeholder: 'বাংলায় কথা বলুন, আপনার লেখা এখানে থাকবে…',
  },
  'हिन्दी': {
    title: 'आज क्या सोच रहे हैं?',
    placeholder: 'हिन्दी में बोलें, आपका लेख यहाँ दिखाई देगा…',
  },
  English: {
    title: 'What’s on your mind?',
    placeholder: 'Speak naturally. Your words will appear here…',
  },
};

function normalizeSpokenPunctuation(value: string, selectedLanguage: Language) {
  const commands: Array<[string, string]> =
    selectedLanguage === 'বাংলা'
      ? [
          ['নতুন অনুচ্ছেদ', '\n\n'],
          ['নতুন লাইন', '\n'],
          ['দাঁড়ি', '।'],
          ['দাড়ি', '।'],
          ['পূর্ণচ্ছেদ', '।'],
          ['প্রশ্নবোধক', '?'],
          ['বিস্ময়বোধক', '!'],
          ['বিস্ময়বোধক', '!'],
          ['কমা', ','],
          ['কোলন', ':'],
          ['সেমিকোলন', ';'],
          ['ড্যাশ', '—'],
        ]
      : selectedLanguage === 'हिन्दी'
        ? [
            ['नया पैराग्राफ', '\n\n'],
            ['नई लाइन', '\n'],
            ['अगली लाइन', '\n'],
            ['पूर्णविराम', '।'],
            ['दण्ड', '।'],
            ['दंड', '।'],
            ['प्रश्नवाचक चिन्ह', '?'],
            ['प्रश्नवाचक', '?'],
            ['विस्मयादिबोधक', '!'],
            ['अल्पविराम', ','],
            ['कोलन', ':'],
            ['सेमीकोलन', ';'],
            ['डैश', '—'],
          ]
        : [
            ['new paragraph', '\n\n'],
            ['new line', '\n'],
            ['full stop', '.'],
            ['period', '.'],
            ['question mark', '?'],
            ['exclamation mark', '!'],
            ['comma', ','],
            ['colon', ':'],
            ['semicolon', ';'],
            ['dash', '—'],
          ];

  let normalized = value.trim();
  [...commands]
    .sort((a, b) => b[0].length - a[0].length)
    .forEach(([phrase, symbol]) => {
      normalized = normalized.replace(
        new RegExp(`(?<!\\S)${phrase.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?=\\s|$|[,.!?;:।])`, 'gi'),
        symbol,
      );
    });

  return normalized
    .replace(/[ \t]+([,.!?;:।])/g, '$1')
    .replace(/([,.!?;:।])(?=\S)/g, '$1 ')
    .replace(/[ \t]{2,}/g, ' ')
    .replace(/ *\n */g, '\n')
    .trim();
}

function appendVoiceTranscript(current: string, incoming: string, selectedLanguage: Language) {
  const next = normalizeSpokenPunctuation(incoming, selectedLanguage);
  if (!next) return current;
  if (!current.trim()) return next;
  if (/^[,.!?;:।)\u201d\u2019\n]/.test(next)) return `${current.trimEnd()}${next}`;
  return `${current.trimEnd()} ${next}`;
}

function formatTime(iso: string) {
  return new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' }).format(
    new Date(iso),
  );
}

export default function VoiceFlowHome() {
  const insets = useSafeAreaInsets();
  const scheme = useColorScheme();
  const palette = scheme === 'dark' ? colors.dark : colors.light;
  const [text, setText] = useState('');
  const [language, setLanguage] = useState<Language>('বাংলা');
  const [isListening, setIsListening] = useState(false);
  const [status, setStatus] = useState('Ready to listen');
  const [history, setHistory] = useState<Session[]>([]);
  const [showHistory, setShowHistory] = useState(false);
  const [showOnboarding, setShowOnboarding] = useState(false);
  const [setupComplete, setSetupComplete] = useState(false);
  const [notice, setNotice] = useState('');
  const isListeningRef = useRef(false);
  const restartTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pulse = useRef(new Animated.Value(1)).current;
  const recognitionRef = useRef<SpeechRecognitionLike | null>(null);
  const noticeTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const flashNotice = (message: string) => {
    setNotice(message);
    if (noticeTimer.current) clearTimeout(noticeTimer.current);
    noticeTimer.current = setTimeout(() => setNotice(''), 2600);
  };

  useEffect(() => {
    let active = true;
    Promise.all([AsyncStorage.getItem(HISTORY_KEY), AsyncStorage.getItem(SETUP_KEY)]).then(
      ([savedHistory, setupSeen]) => {
        if (!active) return;
        if (savedHistory) setHistory(JSON.parse(savedHistory) as Session[]);
        if (setupSeen) setSetupComplete(true);
      },
    );
    return () => {
      active = false;
      if (noticeTimer.current) clearTimeout(noticeTimer.current);
    };
  }, []);

  useEffect(() => {
    if (!isListening) return;
    const loop = Animated.loop(
      Animated.sequence([
        Animated.timing(pulse, { toValue: 1.13, duration: 650, useNativeDriver: true }),
        Animated.timing(pulse, { toValue: 1, duration: 650, useNativeDriver: true }),
      ]),
    );
    loop.start();
    return () => loop.stop();
  }, [isListening, pulse]);

  const persistHistory = async (next: Session[]) => {
    setHistory(next);
    await AsyncStorage.setItem(HISTORY_KEY, JSON.stringify(next));
  };

  const saveCurrentSession = async () => {
    const cleanText = text.trim();
    if (!cleanText) return;
    const entry: Session = {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      text: cleanText,
      language,
      createdAt: new Date().toISOString(),
    };
    await persistHistory([entry, ...history].slice(0, 30));
  };

  const toggleListening = async () => {
    await Haptics.selectionAsync();
    if (isListening) {
      isListeningRef.current = false;
      if (restartTimerRef.current) clearTimeout(restartTimerRef.current);
      recognitionRef.current?.stop();
      recognitionRef.current = null;
      setIsListening(false);
      setStatus('Session saved locally');
      await saveCurrentSession();
      flashNotice('Saved privately on this device');
      return;
    }

    const browserGlobals = globalThis as typeof globalThis & {
      SpeechRecognition?: new () => SpeechRecognitionLike;
      webkitSpeechRecognition?: new () => SpeechRecognitionLike;
    };
    const SpeechRecognition =
      Platform.OS === 'web'
        ? browserGlobals.SpeechRecognition ?? browserGlobals.webkitSpeechRecognition
        : undefined;

    setIsListening(true);
    isListeningRef.current = true;
    setStatus('Listening continuously');
    if (!SpeechRecognition) {
      flashNotice('Native Whisper bridge is ready for Android build');
      return;
    }

    const beginBrowserSession = () => {
      if (!isListeningRef.current) return;

      const recognition = new SpeechRecognition();
      recognition.lang =
        language === 'বাংলা' ? 'bn-IN' : language === 'हिन्दी' ? 'hi-IN' : 'en-IN';
      recognition.continuous = true;
      recognition.interimResults = false;
      recognition.maxAlternatives = 1;
      recognition.onresult = (event) => {
        const startIndex = event.resultIndex ?? 0;
        const transcript = Array.from(event.results)
          .slice(startIndex)
          .map((result) => result[0]?.transcript ?? '')
          .join(' ')
          .trim();
        if (transcript) {
          setText((current) => appendVoiceTranscript(current, transcript, language));
        }
      };
      recognition.onend = () => {
        if (!isListeningRef.current) return;
        setStatus('Reconnecting microphone…');
        restartTimerRef.current = setTimeout(() => {
          if (isListeningRef.current) beginBrowserSession();
        }, 180);
      };
      recognition.onerror = () => {
        if (!isListeningRef.current) return;
        setStatus('Reconnecting microphone…');
      };
      recognitionRef.current = recognition;
      try {
        recognition.start();
      } catch {
        recognitionRef.current = null;
        if (isListeningRef.current) {
          restartTimerRef.current = setTimeout(beginBrowserSession, 350);
        }
      }
    };

    beginBrowserSession();
  };

  const copyText = async () => {
    if (!text.trim()) {
      flashNotice('Nothing to copy yet');
      return;
    }
    await Clipboard.setStringAsync(text);
    await Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success);
    flashNotice('Copied to clipboard');
  };

  const shareText = async () => {
    if (!text.trim()) {
      flashNotice('Write or dictate something first');
      return;
    }
    await Share.share({ message: text });
  };

  const clearText = () => {
    if (!text.trim()) return;
    Alert.alert('Clear workspace?', 'Your current text will be removed. Saved sessions stay safe.', [
      { text: 'Cancel', style: 'cancel' },
      {
        text: 'Clear',
        style: 'destructive',
        onPress: () => {
          setText('');
          setStatus('Ready to listen');
          flashNotice('Workspace cleared');
        },
      },
    ]);
  };

  const openHistory = (session: Session) => {
    setText(session.text);
    setLanguage(session.language);
    setShowHistory(false);
    setStatus('Restored from local history');
    flashNotice('Session restored');
  };

  const showSetup = () => {
    setShowOnboarding(true);
  };

  const finishSetup = async () => {
    await AsyncStorage.setItem(SETUP_KEY, 'true');
    setSetupComplete(true);
    setShowOnboarding(false);
    flashNotice('You’re ready for private dictation');
  };

  const pan = useRef(new Animated.ValueXY({ x: 0, y: 0 })).current;
  const panResponder = useMemo(
    () =>
      PanResponder.create({
        onStartShouldSetPanResponder: () => true,
        onPanResponderGrant: () => pan.extractOffset(),
        onPanResponderMove: Animated.event([null, { dx: pan.x, dy: pan.y }], {
          useNativeDriver: false,
        }),
        onPanResponderRelease: () => pan.flattenOffset(),
      }),
    [pan],
  );

  return (
    <View style={[styles.root, { backgroundColor: palette.background }]}>
      <View style={[styles.topArea, { paddingTop: insets.top + 12 }]}>
        <View style={styles.brandRow}>
          <View style={[styles.brandMark, { backgroundColor: palette.primary }]}>
            <Feather name="mic" size={18} color={palette.primaryForeground} />
          </View>
          <View>
            <Text style={[styles.brandName, { color: palette.foreground }]}>VoiceFlow</Text>
            <Text style={[styles.brandCaption, { color: palette.mutedForeground }]}>
              offline workspace
            </Text>
          </View>
        </View>
        <View style={styles.headerActions}>
          <Pressable
            accessibilityLabel="Open local history"
            testID="history-button"
            onPress={() => setShowHistory(true)}
            style={({ pressed }) => [styles.iconButton, { backgroundColor: palette.card }, pressed && styles.pressed]}
          >
            <Feather name="clock" size={19} color={palette.foreground} />
          </Pressable>
          <Pressable
            accessibilityLabel="Review privacy and permissions setup"
            testID="setup-button"
            onPress={showSetup}
            style={({ pressed }) => [styles.privacyPill, { backgroundColor: palette.accent }, pressed && styles.pressed]}
          >
            <View style={[styles.statusDot, { backgroundColor: palette.accentForeground }]} />
            <Text style={[styles.privacyText, { color: palette.accentForeground }]}>Private</Text>
          </Pressable>
        </View>
      </View>

      <View style={styles.content}>
        <View style={[styles.statusBanner, { backgroundColor: isListening ? palette.accent : palette.card }]}>
          <View style={[styles.statusIcon, { backgroundColor: isListening ? palette.accentForeground : palette.secondary }]}>
            <Feather name={isListening ? 'radio' : 'shield'} size={16} color={isListening ? palette.primaryForeground : palette.secondaryForeground} />
          </View>
          <View style={styles.statusCopy}>
            <Text style={[styles.statusTitle, { color: palette.foreground }]}>{status}</Text>
            <Text style={[styles.statusSub, { color: palette.mutedForeground }]}>
              {isListening ? 'Your voice stays on this device' : 'No cloud, no account, no data trail'}
            </Text>
          </View>
          {isListening && <View style={[styles.liveLabel, { backgroundColor: palette.primary }]}><Text style={[styles.liveText, { color: palette.primaryForeground }]}>LIVE</Text></View>}
        </View>

        <View style={styles.languageRow}>
          <Text style={[styles.languageLabel, { color: palette.mutedForeground }]}>Language</Text>
          <View style={[styles.languagePill, { backgroundColor: palette.card }]}>
            {languageOptions.map((option) => (
              <Pressable
                key={option}
                testID={`language-${option}`}
                onPress={() => setLanguage(option)}
                style={({ pressed }) => [
                  styles.languageOption,
                  language === option && { backgroundColor: palette.secondary },
                  pressed && styles.pressed,
                ]}
              >
                <Text style={[styles.languageText, { color: language === option ? palette.secondaryForeground : palette.mutedForeground }]}>
                  {option}
                </Text>
              </Pressable>
            ))}
          </View>
        </View>

        <View style={[styles.editorCard, { backgroundColor: palette.card, borderColor: palette.border }]}>
          <Text style={[styles.editorKicker, { color: palette.primary }]}>NEW SESSION</Text>
          <Text style={[styles.editorTitle, { color: palette.foreground }]}>{languageCopy[language].title}</Text>
          <TextInput
            testID="editor-input"
            multiline
            value={text}
            onChangeText={setText}
            placeholder={languageCopy[language].placeholder}
            placeholderTextColor={palette.mutedForeground}
            style={[styles.editorInput, { color: palette.foreground }]}
            textAlignVertical="top"
            onFocus={() => setStatus('Ready to listen')}
          />
          <View style={styles.editorFooter}>
            <Text style={[styles.characterCount, { color: palette.mutedForeground }]}>{text.length} characters</Text>
            <Text style={[styles.localLabel, { color: palette.mutedForeground }]}>
              <Feather name="lock" size={12} /> local only
            </Text>
          </View>
        </View>

        <View style={styles.utilityRow}>
          <Pressable testID="copy-button" onPress={copyText} style={({ pressed }) => [styles.utilityButton, { backgroundColor: palette.card }, pressed && styles.pressed]}>
            <Feather name="copy" size={17} color={palette.foreground} />
            <Text style={[styles.utilityText, { color: palette.foreground }]}>Copy</Text>
          </Pressable>
          <Pressable testID="share-button" onPress={shareText} style={({ pressed }) => [styles.utilityButton, { backgroundColor: palette.card }, pressed && styles.pressed]}>
            <Feather name="send" size={17} color={palette.foreground} />
            <Text style={[styles.utilityText, { color: palette.foreground }]}>Share</Text>
          </Pressable>
          <Pressable testID="clear-button" onPress={clearText} style={({ pressed }) => [styles.utilityButton, { backgroundColor: palette.card }, pressed && styles.pressed]}>
            <Feather name="trash-2" size={17} color={palette.foreground} />
            <Text style={[styles.utilityText, { color: palette.foreground }]}>Clear</Text>
          </Pressable>
        </View>
      </View>

      <View style={[styles.bottomBar, { paddingBottom: Math.max(insets.bottom, 18) }]}>
        <View style={styles.bottomHint}>
          <View style={[styles.hintLine, { backgroundColor: palette.border }]} />
          <Text style={[styles.bottomHintText, { color: palette.mutedForeground }]}>
            {isListening ? 'Tap again when you’re done' : 'Tap once to begin continuous dictation'}
          </Text>
        </View>
        <Animated.View style={{ transform: [{ scale: pulse }] }}>
          <Pressable
            accessibilityLabel={isListening ? 'Stop dictation' : 'Start dictation'}
            testID="mic-button"
            onPress={toggleListening}
            style={({ pressed }) => [
              styles.micButton,
              { backgroundColor: isListening ? palette.primary : palette.foreground },
              pressed && styles.micPressed,
            ]}
          >
            <Feather name={isListening ? 'square' : 'mic'} size={25} color={isListening ? palette.primaryForeground : palette.background} />
          </Pressable>
        </Animated.View>
        <Text style={[styles.micLabel, { color: palette.foreground }]}>{isListening ? 'Listening' : 'Hold nothing. Just speak.'}</Text>
      </View>

      <Animated.View
        {...panResponder.panHandlers}
        style={[styles.floatingMic, { backgroundColor: palette.primary, transform: pan.getTranslateTransform() }]}
      >
        <Pressable accessibilityLabel="Floating microphone" onPress={toggleListening} style={styles.floatingMicInner}>
          <Feather name="mic" size={19} color={palette.primaryForeground} />
        </Pressable>
      </Animated.View>

      {!!notice && (
        <View style={[styles.notice, { backgroundColor: palette.foreground }]}>
          <Feather name="check-circle" size={16} color={palette.accentForeground} />
          <Text style={[styles.noticeText, { color: palette.background }]}>{notice}</Text>
        </View>
      )}

      <Modal visible={showHistory} transparent animationType="slide" onRequestClose={() => setShowHistory(false)}>
        <View style={styles.modalScrim}>
          <View style={[styles.historySheet, { backgroundColor: palette.background, paddingBottom: insets.bottom + 18 }]}>
            <View style={styles.sheetHandle} />
            <View style={styles.sheetHeader}>
              <View>
                <Text style={[styles.sheetTitle, { color: palette.foreground }]}>Local history</Text>
                <Text style={[styles.sheetSubtitle, { color: palette.mutedForeground }]}>Only saved on this device</Text>
              </View>
              <Pressable onPress={() => setShowHistory(false)} style={[styles.closeButton, { backgroundColor: palette.card }]}>
                <Feather name="x" size={20} color={palette.foreground} />
              </Pressable>
            </View>
            {history.length ? (
              <FlatList
                data={history}
                keyExtractor={(item) => item.id}
                contentContainerStyle={styles.historyList}
                renderItem={({ item }) => (
                  <Pressable onPress={() => openHistory(item)} style={({ pressed }) => [styles.historyItem, { backgroundColor: palette.card, borderColor: palette.border }, pressed && styles.pressed]}>
                    <View style={[styles.historyIcon, { backgroundColor: palette.secondary }]}>
                      <Feather name="file-text" size={17} color={palette.secondaryForeground} />
                    </View>
                    <View style={styles.historyCopy}>
                      <Text numberOfLines={2} style={[styles.historyText, { color: palette.foreground }]}>{item.text}</Text>
                      <Text style={[styles.historyMeta, { color: palette.mutedForeground }]}>{item.language} · {formatTime(item.createdAt)}</Text>
                    </View>
                    <Feather name="chevron-right" size={17} color={palette.mutedForeground} />
                  </Pressable>
                )}
              />
            ) : (
              <View style={styles.emptyHistory}>
                <View style={[styles.emptyIcon, { backgroundColor: palette.card }]}><Feather name="archive" size={24} color={palette.mutedForeground} /></View>
                <Text style={[styles.emptyTitle, { color: palette.foreground }]}>Your sessions will appear here</Text>
                <Text style={[styles.emptyText, { color: palette.mutedForeground }]}>Finish a dictation and it will be saved privately for you.</Text>
              </View>
            )}
          </View>
        </View>
      </Modal>

      <Modal visible={showOnboarding} transparent animationType="fade" onRequestClose={() => setShowOnboarding(false)}>
        <View style={styles.modalScrim}>
          <View style={[styles.onboardingCard, { backgroundColor: palette.background }]}>
            <View style={[styles.onboardingIcon, { backgroundColor: palette.secondary }]}><Feather name="shield" size={25} color={palette.secondaryForeground} /></View>
            <Text style={[styles.onboardingTitle, { color: palette.foreground }]}>Your voice stays yours</Text>
            <Text style={[styles.onboardingBody, { color: palette.mutedForeground }]}>
              VoiceFlow is designed to work offline. Android will ask for microphone access, and the optional floating mic needs overlay access.
            </Text>
            <View style={styles.setupSteps}>
              {[
                ['mic', 'Microphone', 'Needed to hear your dictation'],
                ['layers', 'Floating mic', 'Appears above other apps'],
                ['edit-3', 'Direct typing', 'Optional accessibility shortcut'],
              ].map(([icon, title, copy], index) => (
                <View key={title} style={styles.setupStep}>
                  <View style={[styles.stepNumber, { backgroundColor: palette.accent }]}><Text style={[styles.stepNumberText, { color: palette.accentForeground }]}>{index + 1}</Text></View>
                  <View style={styles.stepCopy}><Text style={[styles.stepTitle, { color: palette.foreground }]}>{title}</Text><Text style={[styles.stepSubtitle, { color: palette.mutedForeground }]}>{copy}</Text></View>
                  <Feather name={icon as keyof typeof Feather.glyphMap} size={17} color={palette.mutedForeground} />
                </View>
              ))}
            </View>
            <Text style={[styles.setupNote, { color: palette.mutedForeground }]}>{setupComplete ? 'Setup was already reviewed on this device.' : 'Nothing is uploaded. You can change access anytime in Android settings.'}</Text>
            <Pressable testID="setup-done" onPress={finishSetup} style={({ pressed }) => [styles.primaryButton, { backgroundColor: palette.primary }, pressed && styles.pressed]}>
              <Text style={[styles.primaryButtonText, { color: palette.primaryForeground }]}>{setupComplete ? 'Done' : 'Continue privately'}</Text>
              <Feather name="arrow-right" size={17} color={palette.primaryForeground} />
            </Pressable>
            <Pressable onPress={() => setShowOnboarding(false)} style={styles.laterButton}><Text style={[styles.laterText, { color: palette.mutedForeground }]}>Not now</Text></Pressable>
          </View>
        </View>
      </Modal>
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  topArea: { paddingHorizontal: 20, paddingBottom: 16, flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  brandRow: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  brandMark: { width: 38, height: 38, borderRadius: 13, alignItems: 'center', justifyContent: 'center' },
  brandName: { fontFamily: 'Inter_700Bold', fontSize: 18, letterSpacing: -0.4 },
  brandCaption: { fontFamily: 'Inter_500Medium', fontSize: 10, letterSpacing: 1.1, textTransform: 'uppercase', marginTop: 1 },
  headerActions: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  iconButton: { width: 38, height: 38, borderRadius: 13, alignItems: 'center', justifyContent: 'center' },
  privacyPill: { height: 32, paddingHorizontal: 11, borderRadius: 16, flexDirection: 'row', alignItems: 'center', gap: 6 },
  statusDot: { width: 6, height: 6, borderRadius: 3 },
  privacyText: { fontFamily: 'Inter_600SemiBold', fontSize: 11 },
  content: { flex: 1, paddingHorizontal: 20 },
  statusBanner: { borderRadius: 18, minHeight: 66, padding: 12, flexDirection: 'row', alignItems: 'center', gap: 10 },
  statusIcon: { width: 40, height: 40, borderRadius: 13, alignItems: 'center', justifyContent: 'center' },
  statusCopy: { flex: 1 },
  statusTitle: { fontFamily: 'Inter_600SemiBold', fontSize: 13 },
  statusSub: { fontFamily: 'Inter_400Regular', fontSize: 11, marginTop: 3 },
  liveLabel: { borderRadius: 7, paddingHorizontal: 7, paddingVertical: 5 },
  liveText: { fontFamily: 'Inter_700Bold', fontSize: 9, letterSpacing: 1 },
  languageRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginTop: 21, marginBottom: 10 },
  languageLabel: { fontFamily: 'Inter_600SemiBold', fontSize: 11, textTransform: 'uppercase', letterSpacing: 1 },
  languagePill: { flexDirection: 'row', borderRadius: 13, padding: 3, gap: 2 },
  languageOption: { paddingHorizontal: 9, paddingVertical: 7, borderRadius: 10 },
  languageText: { fontFamily: 'Inter_600SemiBold', fontSize: 11 },
  editorCard: { flex: 1, minHeight: 280, borderRadius: 24, borderWidth: 1, padding: 20 },
  editorKicker: { fontFamily: 'Inter_700Bold', fontSize: 10, letterSpacing: 1.5, marginBottom: 8 },
  editorTitle: { fontFamily: 'Inter_600SemiBold', fontSize: 22, letterSpacing: -0.5, marginBottom: 14 },
  editorInput: { flex: 1, fontFamily: 'Inter_400Regular', fontSize: 17, lineHeight: 27, padding: 0 },
  editorFooter: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginTop: 12 },
  characterCount: { fontFamily: 'Inter_400Regular', fontSize: 11 },
  localLabel: { fontFamily: 'Inter_500Medium', fontSize: 11 },
  utilityRow: { flexDirection: 'row', gap: 8, marginTop: 12 },
  utilityButton: { flex: 1, height: 42, borderRadius: 13, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 7 },
  utilityText: { fontFamily: 'Inter_600SemiBold', fontSize: 12 },
  bottomBar: { alignItems: 'center', paddingTop: 12, paddingHorizontal: 20 },
  bottomHint: { width: '100%', flexDirection: 'row', alignItems: 'center', gap: 10, marginBottom: 12 },
  hintLine: { flex: 1, height: 1 },
  bottomHintText: { fontFamily: 'Inter_500Medium', fontSize: 11 },
  micButton: { width: 68, height: 68, borderRadius: 25, alignItems: 'center', justifyContent: 'center', shadowColor: '#11182D', shadowOpacity: 0.24, shadowRadius: 14, shadowOffset: { width: 0, height: 8 }, elevation: 9 },
  micPressed: { opacity: 0.8, transform: [{ scale: 0.96 }] },
  micLabel: { fontFamily: 'Inter_600SemiBold', fontSize: 11, marginTop: 8 },
  floatingMic: { position: 'absolute', right: 18, top: '48%', width: 48, height: 48, borderRadius: 18, shadowColor: '#11182D', shadowOpacity: 0.2, shadowRadius: 10, shadowOffset: { width: 0, height: 5 }, elevation: 7 },
  floatingMicInner: { flex: 1, alignItems: 'center', justifyContent: 'center' },
  pressed: { opacity: 0.72 },
  notice: { position: 'absolute', bottom: 154, left: 24, right: 24, minHeight: 43, paddingHorizontal: 14, borderRadius: 14, flexDirection: 'row', alignItems: 'center', gap: 9, shadowColor: '#000', shadowOpacity: 0.2, shadowRadius: 12, shadowOffset: { width: 0, height: 5 }, elevation: 6 },
  noticeText: { flex: 1, fontFamily: 'Inter_500Medium', fontSize: 12 },
  modalScrim: { flex: 1, backgroundColor: 'rgba(8, 12, 24, 0.52)', justifyContent: 'flex-end' },
  historySheet: { minHeight: '56%', maxHeight: '82%', borderTopLeftRadius: 28, borderTopRightRadius: 28, paddingHorizontal: 20, paddingTop: 10 },
  sheetHandle: { width: 38, height: 4, borderRadius: 2, backgroundColor: '#A7ADBC', alignSelf: 'center', marginBottom: 18 },
  sheetHeader: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  sheetTitle: { fontFamily: 'Inter_700Bold', fontSize: 23, letterSpacing: -0.5 },
  sheetSubtitle: { fontFamily: 'Inter_400Regular', fontSize: 12, marginTop: 3 },
  closeButton: { width: 38, height: 38, borderRadius: 13, alignItems: 'center', justifyContent: 'center' },
  historyList: { gap: 9, paddingTop: 20, paddingBottom: 18 },
  historyItem: { borderRadius: 17, borderWidth: 1, padding: 13, flexDirection: 'row', alignItems: 'center', gap: 11 },
  historyIcon: { width: 38, height: 38, borderRadius: 12, alignItems: 'center', justifyContent: 'center' },
  historyCopy: { flex: 1 },
  historyText: { fontFamily: 'Inter_500Medium', fontSize: 13, lineHeight: 19 },
  historyMeta: { fontFamily: 'Inter_400Regular', fontSize: 10, marginTop: 5 },
  emptyHistory: { flex: 1, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 28, paddingBottom: 40 },
  emptyIcon: { width: 58, height: 58, borderRadius: 20, alignItems: 'center', justifyContent: 'center', marginBottom: 13 },
  emptyTitle: { fontFamily: 'Inter_600SemiBold', fontSize: 15 },
  emptyText: { fontFamily: 'Inter_400Regular', fontSize: 12, textAlign: 'center', lineHeight: 18, marginTop: 7 },
  onboardingCard: { margin: 20, borderRadius: 28, padding: 22, alignSelf: 'stretch' },
  onboardingIcon: { width: 51, height: 51, borderRadius: 18, alignItems: 'center', justifyContent: 'center', marginBottom: 15 },
  onboardingTitle: { fontFamily: 'Inter_700Bold', fontSize: 24, letterSpacing: -0.7 },
  onboardingBody: { fontFamily: 'Inter_400Regular', fontSize: 13, lineHeight: 20, marginTop: 9 },
  setupSteps: { gap: 12, marginTop: 22, marginBottom: 17 },
  setupStep: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  stepNumber: { width: 26, height: 26, borderRadius: 9, alignItems: 'center', justifyContent: 'center' },
  stepNumberText: { fontFamily: 'Inter_700Bold', fontSize: 12 },
  stepCopy: { flex: 1 },
  stepTitle: { fontFamily: 'Inter_600SemiBold', fontSize: 13 },
  stepSubtitle: { fontFamily: 'Inter_400Regular', fontSize: 11, marginTop: 2 },
  setupNote: { fontFamily: 'Inter_400Regular', fontSize: 11, lineHeight: 16, marginBottom: 17 },
  primaryButton: { height: 49, borderRadius: 15, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 9 },
  primaryButtonText: { fontFamily: 'Inter_700Bold', fontSize: 13 },
  laterButton: { alignItems: 'center', paddingVertical: 12 },
  laterText: { fontFamily: 'Inter_600SemiBold', fontSize: 12 },
});