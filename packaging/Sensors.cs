// Local read-only worker. Compiles against .NET Framework and ships with SystemPulse.
// No installation, elevation, network access or changes to sensor controls.
using System;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Text;
using LibreHardwareMonitor.Hardware;

[assembly: AssemblyTitle("SystemPulse Sensors")]
[assembly: AssemblyProduct("SystemPulse")]
[assembly: AssemblyVersion("1.1.1.0")]

internal static class Sensors
{
    static string Field(string s)
    {
        return s.Replace('\t', ' ').Replace('\r', ' ').Replace('\n', ' ');
    }

    static void Sample(IHardware device, StringBuilder output)
    {
        try
        {
            device.Update();
            foreach (ISensor sensor in device.Sensors)
            {
                float? value = sensor.Value;
                if (!value.HasValue || float.IsNaN(value.Value) || float.IsInfinity(value.Value)) continue;
                switch (sensor.SensorType)
                {
                    case SensorType.Temperature:
                    case SensorType.Power:
                    case SensorType.Voltage:
                    case SensorType.Fan:
                    case SensorType.Clock:
                    case SensorType.SmallData:
                    case SensorType.Load:
                        output.Append(Field(sensor.Identifier.ToString())).Append('\t')
                              .Append(Field(sensor.Name)).Append('\t')
                              .Append(sensor.SensorType.ToString()).Append('\t')
                              .AppendLine(value.Value.ToString("R", CultureInfo.InvariantCulture));
                        break;
                }
            }
            foreach (IHardware child in device.SubHardware) Sample(child, output);
        }
        catch (Exception) { /* Other devices can still supply valid readings. */ }
    }

    [STAThread]
    static int Main()
    {
        var computer = new Computer();
        try
        {
            using (var input = new StreamReader(Console.OpenStandardInput(), Encoding.ASCII))
            using (var output = new StreamWriter(Console.OpenStandardOutput(), new UTF8Encoding(false)))
            {
                computer.Open();
                try { computer.IsCpuEnabled = true; } catch (Exception e) { Console.Error.WriteLine(e.Message); }
                try { computer.IsGpuEnabled = true; } catch (Exception e) { Console.Error.WriteLine(e.Message); }
                while (input.ReadLine() == "read")
                {
                    var lines = new StringBuilder();
                    foreach (IHardware device in computer.Hardware) Sample(device, lines);
                    output.Write(lines.ToString());
                    output.WriteLine("END");
                    output.Flush();
                }
            }
            return 0;
        }
        catch (Exception error) { Console.Error.WriteLine(error); return 1; }
        finally { try { computer.Close(); } catch (Exception) { } }
    }
}
