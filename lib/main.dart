import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

const blue = Color(0xff2647d8),
    ink = Color(0xff142040),
    mint = Color(0xff91ffdb),
    bg = Color(0xfff2f5fc);
void main() => runApp(
  MaterialApp(
    debugShowCheckedModeBanner: false,
    theme: ThemeData(
      useMaterial3: true,
      colorScheme: ColorScheme.fromSeed(seedColor: blue, primary: blue),
      scaffoldBackgroundColor: bg,
      appBarTheme: const AppBarTheme(
        backgroundColor: bg,
        foregroundColor: ink,
        surfaceTintColor: Colors.transparent,
      ),
    ),
    home: const Home(),
  ),
);

class Home extends StatefulWidget {
  const Home({super.key});
  @override
  State<Home> createState() => PageState();
}

class PageState extends State<Home> {
  static const api = MethodChannel('nova');
  final qr = <String, Uint8List>{};
  bool retry = false;
  String page = 'home', address = '', pin = '', mode = 'Wi-Fi';
  final ip = TextEditingController(), message = TextEditingController();
  Map devices = {};
  List? incoming, outgoing;
  bool accepted = false, confirmed = false;
  int tx = 0, rx = 0;
  final up = Stopwatch(), down = Stopwatch();
  String rate(bool receive, int done) {
    final watch = receive ? down : up;
    if (done == 0 || watch.elapsedMilliseconds < 250) return "";
    return " • ${(done * 1000 / 1048576 / watch.elapsedMilliseconds).toStringAsFixed(2)} MiB/s";
  }

  final log = <(String, int)>[];
  void call(String method, [String arg = '']) => api.invokeMethod(method, arg);
  void toast(String s) {
    if (s.isNotEmpty)
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(SnackBar(content: Text(s)));
  }

  void add(String s, int kind) {
    log.insert(0, (s, kind));
    if (log.length > 300) log.removeLast();
  }

  @override
  void initState() {
    super.initState();
    api.setMethodCallHandler((m) async {
      if (!mounted) return;
      final a = m.arguments;
      setState(() {
        switch (m.method) {
          case 'retry':
            retry = a;
          case 'qr':
            qr[a[0]] = a[1];
          case 'scanned':
            if (page == 'wifi') {
              ip.text = a;
              WidgetsBinding.instance.addPostFrameCallback((_) {
                if (mounted && page == 'wifi') start(a);
              });
            }
          case 'selection':
            selected = List<String>.from(a);
          case 'devices':
            devices = a;
            page = 'bt';
            mode = 'Bluetooth';
          case 'address':
            address = a;
          case 'verify':
            pin = a;
            page = 'verify';
          case 'ready':
            page = 'room';
          case 'chat':
            add(a, 0);
          case 'request':
            incoming = a;
            down
              ..stop()
              ..reset();
            accepted = false;
            rx = 0;
          case 'offer':
            outgoing = a;
            tx = 0;
            up
              ..stop()
              ..reset();
          case 'tx':
            up.start();
            tx = a;
          case 'rx':
            down.start();
            rx = a;
          case 'sent':
            outgoing = null;
            add(a, 2);
          case 'saved':
            incoming = null;
            add('Saved to Downloads/NovaShare · $a', 2);
          case 'noSpace':
            incoming = null;
            toast(a);
          case 'error':
            toast(a);
          case 'closed':
            page = 'home';
            incoming = outgoing = null;
            log.clear();
            message.clear();
            toast(a);
        }
      });
    });
  }

  void start([String target = '']) {
    setState(() {
      page = 'wait';
      qr.clear();
      retry = false;
      address = '';
      confirmed = false;
    });
    call(mode == 'Wi-Fi' ? 'wifi' : 'radio', target);
  }

  Future<void> back() async {
    if (page == 'wifi' || page == 'bt') {
      setState(() => page = 'home');
      return;
    }
    if (page == 'room' &&
        await showDialog<bool>(
              context: context,
              builder: (c) => AlertDialog(
                title: const Text('End session?'),
                content: const Text(
                  'Chat will be cleared and active transfers will stop. Saved files stay on your phone.',
                ),
                actions: [
                  TextButton(
                    onPressed: () => Navigator.pop(c, false),
                    child: const Text('Stay'),
                  ),
                  FilledButton(
                    onPressed: () => Navigator.pop(c, true),
                    child: const Text('Disconnect'),
                  ),
                ],
              ),
            ) !=
            true)
      return;
    call('stop');
  }

  Widget title(String t, [double size = 26]) => Text(
    t,
    style: TextStyle(
      color: ink,
      fontSize: size,
      fontWeight: FontWeight.w800,
      letterSpacing: -.5,
    ),
  );
  Widget note(String t) =>
      Text(t, style: const TextStyle(color: Color(0xff52617c), height: 1.45));
  Widget box(List<Widget> children) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      color: Colors.white,
      borderRadius: BorderRadius.circular(22),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: children,
    ),
  );
  Widget button(String t, IconData i, VoidCallback action) => FilledButton.icon(
    style: FilledButton.styleFrom(
      minimumSize: const Size(0, 52),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(15)),
    ),
    onPressed: action,
    icon: Icon(i),
    label: Text(t),
  );
  Widget tile(
    String name,
    String detail,
    IconData icon,
    VoidCallback action,
  ) => Material(
    color: Colors.white,
    borderRadius: BorderRadius.circular(22),
    child: ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
      leading: CircleAvatar(
        radius: 24,
        backgroundColor: const Color(0xffe9eeff),
        child: Icon(icon, color: blue),
      ),
      title: title(name, 18),
      subtitle: note(detail),
      trailing: const Icon(Icons.chevron_right),
      onTap: action,
    ),
  );
  List<String> selected = [];
  Widget categories({bool sheet = false}) => box([
    title('Choose files', 20),
    LayoutBuilder(
      builder: (_, c) => Wrap(
        spacing: 6,
        runSpacing: 8,
        children: [
          for (final item in const [
            ('Photos', Icons.photo_library_outlined, 0xff2854c9),
            ('Videos', Icons.videocam_outlined, 0xff7542bf),
            ('Audio', Icons.headphones_rounded, 0xffad3971),
            ('Documents', Icons.description_outlined, 0xff00796b),
            ('PDF', Icons.picture_as_pdf_outlined, 0xffbe4230),
            ('All files', Icons.folder_outlined, 0xff98600a),
          ])
            SizedBox(
              width: (c.maxWidth - 13) / 3,
              child: Material(
                color: Color(item.$3).withAlpha(18),
                borderRadius: BorderRadius.circular(15),
                child: InkWell(
                  borderRadius: BorderRadius.circular(15),
                  onTap: () {
                    if (sheet) Navigator.pop(context);
                    call('pick', item.$1);
                  },
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      vertical: 13,
                      horizontal: 3,
                    ),
                    child: Column(
                      children: [
                        Icon(item.$2, color: Color(item.$3), size: 27),
                        const SizedBox(height: 5),
                        FittedBox(
                          child: Text(
                            item.$1,
                            style: const TextStyle(
                              fontWeight: FontWeight.w600,
                              color: ink,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    ),
    note(
      'Allow media access for recent items, or use All files to pick individual files.',
    ),
    if (selected.isNotEmpty && !sheet)
      button('Review ${selected.length} selected', Icons.checklist, review),
  ]);
  void attach() => showModalBottomSheet(
    context: context,
    isScrollControlled: true,
    useSafeArea: true,
    builder: (_) =>
        SafeArea(child: SingleChildScrollView(child: categories(sheet: true))),
  );
  void review() {
    showModalBottomSheet(
      context: context,
      useSafeArea: true,
      isScrollControlled: true,
      builder: (ctx) => SafeArea(
        child: SingleChildScrollView(
          child: box([
            title('Selected files', 19),
            for (int i = 0; i < selected.length; i++)
              ListTile(
                contentPadding: EdgeInsets.zero,
                title: Text(
                  selected[i],
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
                trailing: IconButton(
                  icon: const Icon(Icons.close),
                  onPressed: () {
                    Navigator.pop(ctx);
                    call('remove', i.toString());
                  },
                ),
              ),
            if (page == 'room')
              button('Send ${selected.length} files', Icons.send, () {
                Navigator.pop(ctx);
                if (page == 'room') call('sendSelected');
              })
            else
              note('Connect to another phone, then review and send.'),
            TextButton(
              onPressed: () {
                Navigator.pop(ctx);
                call('clear');
              },
              child: const Text('Clear selection'),
            ),
          ]),
        ),
      ),
    );
  }

  List<Widget> content() => switch (page) {
    'home' => [
      categories(),
      title('Choose a connection', 20),
      tile('Wi-Fi or hotspot', 'Best for large files', Icons.wifi_rounded, () {
        mode = 'Wi-Fi';
        setState(() => page = 'wifi');
      }),
      tile(
        'Bluetooth',
        'For paired Android phones',
        Icons.bluetooth_rounded,
        () => call('bt'),
      ),
      tile(
        'Downloads',
        'Files saved in NovaShare',
        Icons.folder_outlined,
        () => call('downloads'),
      ),
      note(
        'Bluetooth may ask for Nearby devices access. You choose which files to share and accept each incoming file.',
      ),
    ],
    'wifi' || 'bt' => [
      title(mode),
      note(
        page == 'wifi'
            ? 'Connect both phones to the same Wi-Fi or one phone’s hotspot. Only one phone needs to host.'
            : 'Pair both phones in Android settings first. Host on one phone, then select it on the other.',
      ),
      box([
        title('1   Start a session', 18),
        button('Host on this phone', Icons.sensors, start),
      ]),
      box([
        title('2   Join from the other phone', 17),
        if (page == 'wifi') ...[
          button('Scan QR code', Icons.qr_code_scanner, () => call('scan')),
          TextField(
            controller: ip,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: const InputDecoration(
              border: OutlineInputBorder(),
              labelText: 'Host IP address',
              hintText: '192.168.1.10',
            ),
          ),
          button('Connect', Icons.arrow_forward, () {
            final s = ip.text.trim();
            if (s.split('.').length != 4 ||
                s
                    .split('.')
                    .any(
                      (p) =>
                          !RegExp(r'^\d{1,3}$').hasMatch(p) ||
                          int.parse(p) > 255,
                    )) {
              toast('Enter the IP shown on the host phone.');
              return;
            }
            start(s);
          }),
        ] else ...[
          if (devices.isEmpty) note('No paired phones found.'),
          for (final d in devices.entries)
            ListTile(
              title: Text(d.value),
              subtitle: Text(d.key),
              onTap: () => start(d.key),
            ),
          TextButton(
            onPressed: () => call('bt'),
            child: const Text('Refresh paired devices'),
          ),
        ],
      ]),
      if (page == 'bt')
        TextButton(
          onPressed: () => call('settings'),
          child: const Text('Bluetooth settings'),
        ),
    ],
    'wait' => [
      const SizedBox(height: 42),
      const Center(child: CircularProgressIndicator()),
      title(address.isEmpty ? 'Connecting…' : 'Waiting for a phone'),
      if (address.isNotEmpty)
        box([
          note(
            mode == 'Wi-Fi'
                ? 'Enter this address on the other phone. If several appear, use the one on your shared network.'
                : 'Select this phone on the other device.',
          ),
          if (qr.isNotEmpty)
            for (final entry in qr.entries) ...[
              Image.memory(entry.value, height: 210, fit: BoxFit.contain),
              Center(child: SelectableText(entry.key)),
            ]
          else
            SelectableText(
              address,
              style: const TextStyle(
                fontSize: 24,
                color: blue,
                fontWeight: FontWeight.bold,
              ),
            ),
        ]),
      note('Keep both apps open until paired.'),
      TextButton(onPressed: back, child: const Text('Cancel')),
    ],
    _ => [
      const Icon(Icons.shield_outlined, size: 72, color: blue),
      title('Check both screens'),
      box([
        note(
          'Confirm only matching codes. A notification keeps the session visible during background transfers.',
        ),
        Center(
          child: Text(
            pin,
            style: const TextStyle(
              fontSize: 38,
              letterSpacing: 6,
              fontWeight: FontWeight.bold,
              color: blue,
            ),
          ),
        ),
        if (!confirmed)
          button('Codes match', Icons.done, () {
            setState(() => confirmed = true);
            call('yes');
          })
        else
          note('Waiting for the other phone…'),
        TextButton(onPressed: back, child: const Text('Disconnect')),
      ]),
    ],
  };
  String bytes(int n) => n < 0
      ? 'Unknown size'
      : n < 1024
      ? '$n B'
      : n < 1048576
      ? '${(n / 1024).toStringAsFixed(1)} KB'
      : '${(n / 1048576).toStringAsFixed(1)} MB';
  Widget progress(List item, int done, bool receive) => Padding(
    padding: const EdgeInsets.only(bottom: 8),
    child: box([
      Text(
        '${receive ? "Incoming" : "Sending"} · ${item[0]}',
        maxLines: 3,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(fontWeight: FontWeight.bold),
      ),
      note(
        '${bytes(done)} / ${bytes(item[1])}${rate(receive, done)} ${receive ? "" : " • ${item[2]} queued"}',
      ),
      if (receive && !accepted)
        Row(
          children: [
            TextButton(
              onPressed: () {
                call('reject');
                setState(() => incoming = null);
              },
              child: const Text('Decline'),
            ),
            const Spacer(),
            FilledButton(
              onPressed: () {
                call('accept');
                setState(() => accepted = true);
              },
              child: const Text('Save file'),
            ),
          ],
        )
      else ...[
        LinearProgressIndicator(
          value: item[1] > 0 ? (done / item[1]).clamp(0.0, 1.0) : null,
        ),
        if (!receive && done == 0) note('Waiting for acceptance…'),
      ],
    ]),
  );
  void send() {
    final s = message.text.trim();
    if (s.isEmpty) return;
    call('chat', s);
    message.clear();
    setState(() => add(s, 1));
  }

  Widget room() => Column(
    children: [
      Text(
        retry
            ? 'Reconnecting… Keep both devices nearby.'
            : '$mode  •  Encrypted  •  Background enabled',
        style: const TextStyle(color: blue, fontSize: 12),
      ),
      Flexible(
        flex: 2,
        fit: FlexFit.loose,
        child: SingleChildScrollView(
          child: Column(
            children: [
              if (selected.isNotEmpty)
                button(
                  "Review & send (${selected.length})",
                  Icons.send,
                  review,
                ),
              if (incoming != null) progress(incoming!, rx, true),
              if (outgoing != null) progress(outgoing!, tx, false),
            ],
          ),
        ),
      ),
      Expanded(
        flex: 3,
        child: log.isEmpty
            ? Center(child: note('Send a message or tap + to share files.'))
            : ListView.builder(
                reverse: true,
                itemCount: log.length,
                itemBuilder: (_, i) {
                  final (s, k) = log[i];
                  return Align(
                    alignment: [
                      Alignment.centerLeft,
                      Alignment.centerRight,
                      Alignment.center,
                    ][k],
                    child: Container(
                      constraints: const BoxConstraints(maxWidth: 300),
                      margin: const EdgeInsets.symmetric(vertical: 5),
                      padding: const EdgeInsets.all(13),
                      decoration: BoxDecoration(
                        color: [Colors.white, blue, const Color(0xffdcf5ed)][k],
                        borderRadius: BorderRadius.circular(16),
                      ),
                      child: SelectableText(
                        s,
                        style: TextStyle(color: k == 1 ? Colors.white : ink),
                      ),
                    ),
                  );
                },
              ),
      ),
      Row(
        children: [
          IconButton.filled(
            tooltip: 'Send files',
            onPressed: attach,
            icon: const Icon(Icons.add),
          ),
          Expanded(
            child: TextField(
              controller: message,
              maxLength: 4000,
              decoration: const InputDecoration(
                hintText: 'Message',
                counterText: '',
                filled: true,
                fillColor: Colors.white,
                border: OutlineInputBorder(
                  borderSide: BorderSide.none,
                  borderRadius: BorderRadius.all(Radius.circular(22)),
                ),
              ),
              onSubmitted: (_) => send(),
            ),
          ),
          IconButton(
            onPressed: send,
            icon: const Icon(Icons.send_rounded, color: blue),
          ),
        ],
      ),
    ],
  );
  @override
  Widget build(BuildContext c) => PopScope(
    canPop: page == 'home',
    onPopInvokedWithResult: (did, _) {
      if (!did) back();
    },
    child: Scaffold(
      appBar: AppBar(
        leading: page == 'home'
            ? const Icon(Icons.swap_vert_circle_rounded, color: blue, size: 34)
            : BackButton(onPressed: back),
        titleSpacing: 0,
        title: title(page == 'room' ? 'Private session' : 'NovaShare', 21),
        actions: [
          if (page == 'room')
            IconButton(onPressed: back, icon: const Icon(Icons.logout)),
        ],
      ),
      body: SafeArea(
        child: Center(
          child: Container(
            alignment: Alignment.topCenter,
            constraints: const BoxConstraints(maxWidth: 570),
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
            child: page == 'room'
                ? room()
                : ListView(
                    children: [
                      for (final w in content())
                        Padding(
                          padding: const EdgeInsets.only(bottom: 15),
                          child: w,
                        ),
                    ],
                  ),
          ),
        ),
      ),
    ),
  );
}
